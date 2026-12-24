package com.centralis.launcher

import com.centralis.launcher.core.obd.Obd2ProtocolParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ObdMultiPidTest {
    @Test
    fun `single frame multi pid answer splits into single answers`() {
        val m = Obd2ProtocolParser.splitMultiPid01("410C1AF80D32\r\r>", listOf(0x0C, 0x0D))
        assertEquals("410C1AF8", m[0x0C])
        assertEquals("410D32", m[0x0D])
        assertEquals(1726, Obd2ProtocolParser.parseRpm(m.getValue(0x0C)))
        assertEquals(50, Obd2ProtocolParser.parseSpeedKmh(m.getValue(0x0D)))
    }

    @Test
    fun `iso-tp multi frame answer with spaces and searching prefix`() {
        val raw = "SEARCHING...\r00B\r0: 41 0D 32 0C 1A F8\r1: 11 59 04 9B 0B 4A\r\r>"
        val m = Obd2ProtocolParser.splitMultiPid01(raw, listOf(0x0D, 0x0C, 0x11, 0x04, 0x0B))
        assertEquals(5, m.size)
        assertEquals("41114A".length, m.getValue(0x0B).length)
        assertEquals(34, Obd2ProtocolParser.parseThrottlePercent(m.getValue(0x11)))
    }

    @Test
    fun `unsupported pids are simply absent and no data yields empty`() {
        val m = Obd2ProtocolParser.splitMultiPid01("410D32\r>", listOf(0x0D, 0x5E))
        assertEquals(setOf(0x0D), m.keys)
        assertTrue(Obd2ProtocolParser.splitMultiPid01("NO DATA\r>", listOf(0x0D)).isEmpty())
    }
}
