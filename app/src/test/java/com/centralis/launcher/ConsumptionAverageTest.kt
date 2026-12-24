package com.centralis.launcher

import com.centralis.launcher.core.obd.ConsumptionAverage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConsumptionAverageTest {
    @Test fun noFigureUntilThereIsEnoughRoad() {
        assertNull(ConsumptionAverage().kmPerLiter)
        assertNull(ConsumptionAverage().add(0.01, 0.1).kmPerLiter)
    }

    @Test fun addsUpAcrossDrivesAndCountsIdling() {
        var a = ConsumptionAverage(sinceMs = 5L)
        a = a.add(1.0, 12.0)          // a drive
        a = a.add(0.2, 0.0)           // idling at a light: fuel without distance
        a = a.add(0.8, 12.0)          // another drive
        assertEquals(12.0f, a.kmPerLiter!!, 0.01f)
        assertEquals(24.0, a.km, 1e-9)
        assertEquals(5L, a.sinceMs)
    }

    @Test fun badSamplesAreIgnored() {
        val a = ConsumptionAverage(2.0, 20.0)
        assertEquals(a, a.add(-1.0, 3.0))
        assertEquals(a, a.add(Double.NaN, 3.0))
    }
}
