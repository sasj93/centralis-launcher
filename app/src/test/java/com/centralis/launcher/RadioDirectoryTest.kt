package com.centralis.launcher

import com.centralis.launcher.core.radio.RadioDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioDirectoryTest {
    @Test
    fun `stations resolve by frequency`() {
        val first = RadioDirectory.fm.first()
        assertEquals(first.name, RadioDirectory.nameFor(false, first.frequency))
        assertNull(RadioDirectory.nameFor(false, 87.7f))
        val am = RadioDirectory.am.first()
        assertEquals(am.name, RadioDirectory.nameFor(true, am.frequency))
    }

    @Test
    fun `default banks are twelve distinct named stations`() {
        val all = RadioDirectory.defaultFm1 + RadioDirectory.defaultFm2
        assertEquals(12, all.toSet().size)
        assertTrue(all.all { RadioDirectory.nameFor(false, it) != null })
    }

    @Test
    fun `directory has no duplicate frequencies`() {
        assertEquals(RadioDirectory.fm.size, RadioDirectory.fm.map { it.id }.toSet().size)
    }
}
