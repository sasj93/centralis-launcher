package com.centralis.launcher

import com.centralis.launcher.core.system.HeadlightMonitor
import org.junit.Assert.assertEquals
import org.junit.Test

class HeadlightMonitorTest {
    @Test
    fun `panel_lights sysfs values map to headlight state`() {
        assertEquals(true, HeadlightMonitor.parsePanelLights("1\n"))
        assertEquals(false, HeadlightMonitor.parsePanelLights("0"))
        assertEquals(null, HeadlightMonitor.parsePanelLights(""))
        assertEquals(null, HeadlightMonitor.parsePanelLights(null))
        assertEquals(null, HeadlightMonitor.parsePanelLights("garbage"))
    }
}
