package com.centralis.launcher

import com.centralis.launcher.core.obd.CanSniff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CanSniffTest {
    @Test fun parses_monitor_lines_and_drops_noise() {
        assertEquals("156" to "0102030405060708", CanSniff.parseLine("1560102030405060708", 3))
        assertEquals("18DAF110" to "0341", CanSniff.parseLine("18DAF1100341", 8))
        assertNull(CanSniff.parseLine("BUFFER FULL", 3))
        assertNull(CanSniff.parseLine("STOPPED", 3))
        assertNull(CanSniff.parseLine(">", 3))
        assertEquals(2, CanSniff.parse("1560102\rSEARCHING...\r17C0A0B\r>", 3).size)
    }

    @Test fun finds_the_bytes_that_only_move_with_the_wheel() {
        // 156: bytes 0-1 = steering (still at rest, sweeps while turning); byte 7 = rolling counter.
        fun f(angle: Int, counter: Int) = String.format("%04X0000000000%02X", angle and 0xFFFF, counter and 0xFF)
        val still = mapOf("11:156" to (0 until 12).map { f(3, it) }, "11:17C" to (0 until 12).map { String.format("%02X00", 20 + it % 5) })
        val turning = mapOf(
            "11:156" to (0 until 30).map { f(-2000 + it * 140, it) },
            "11:17C" to (0 until 30).map { String.format("%02X00", 20 + it % 5) }      // engine value: moves by itself
        )
        val found = CanSniff.analyse(still, turning)
        assertTrue(found.isNotEmpty())
        assertEquals("11:156", found.first().id)
        // Both bytes of the angle qualify (the low one takes more values and may rank first).
        assertTrue(found.first().byteIndex in 0..1)
        assertTrue(found.any { it.id == "11:156" && it.byteIndex == 0 && it.span > 3000 })
        // The counter (changes in both recordings) and the engine value are not candidates.
        assertTrue(found.none { it.id == "11:17C" })
        assertTrue(found.none { it.id == "11:156" && it.byteIndex == 7 })
    }

    @Test fun nothing_found_when_nothing_follows_the_wheel() {
        val same = mapOf("11:1D0" to (0 until 20).map { String.format("%02X", it) })
        assertTrue(CanSniff.analyse(same, same).isEmpty())
    }
}
