package com.centralis.launcher

import com.centralis.launcher.core.telemetry.OdometerAnchor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OdometerAnchorTest {
    @Test fun firstReadingOnlyAnchors() {
        val s = OdometerAnchor.step(131_505.0, null, null, 4_200)
        assertEquals(131_505.0, s.odoKm, 1e-9)
        assertEquals(OdometerAnchor(131_505.0, 4_200), s.anchor)
    }

    @Test fun distanceDrivenWhileOffIsRecovered() {
        // Anchored at 131505 with the counter at 4200; the unit was off for 37 km.
        val anchor = OdometerAnchor(131_505.0, 4_200)
        val s = OdometerAnchor.step(131_505.3, anchor, null, 4_237)
        assertEquals(131_541.0, s.odoKm, 1e-9)   // within 1 km of 131542
        assertEquals(anchor, s.anchor)
    }

    @Test fun smallDifferencesAreLeftAlone() {
        val anchor = OdometerAnchor(131_505.0, 4_200)
        assertEquals(131_510.6, OdometerAnchor.step(131_510.6, anchor, 4_205, 4_205).odoKm, 1e-9)
    }

    @Test fun turningOverMakesTheAnchorExactAndThenHoldsTheOdometer() {
        var anchor: OdometerAnchor? = OdometerAnchor(131_505.0, 4_200)
        val t = OdometerAnchor.step(131_505.8, anchor, 4_200, 4_201)
        anchor = t.anchor
        assertTrue(anchor!!.exact)
        assertEquals(131_505.8, anchor.odoKm, 1e-9)
        // Ten km later our speed integration is 0.5 km short: the turn-over pulls it back.
        val later = OdometerAnchor.step(131_515.3, anchor, 4_210, 4_211)
        assertEquals(131_515.8, later.odoKm, 1e-9)
        // And an overcount is cut to the slack allowed for the polling delay.
        val over = OdometerAnchor.step(131_517.0, anchor, 4_210, 4_211)
        assertEquals(131_515.8 + OdometerAnchor.POLL_SLACK_KM, over.odoKm, 1e-9)
    }

    @Test fun clearedCodesStartANewAnchor() {
        val s = OdometerAnchor.step(131_900.0, OdometerAnchor(131_505.0, 4_200, exact = true), null, 3)
        assertEquals(131_900.0, s.odoKm, 1e-9)
        assertEquals(OdometerAnchor(131_900.0, 3), s.anchor)
    }

    @Test fun saturatedCounterIsIgnored() {
        val anchor = OdometerAnchor(131_505.0, 4_200)
        assertEquals(OdometerAnchor.Step(140_000.0, anchor), OdometerAnchor.step(140_000.0, anchor, null, 65_535))
    }
}
