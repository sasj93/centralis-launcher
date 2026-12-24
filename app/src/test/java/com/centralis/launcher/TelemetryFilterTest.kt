package com.centralis.launcher

import com.centralis.launcher.core.telemetry.SpeedAlertLevel
import com.centralis.launcher.core.telemetry.TelemetryMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TelemetryFilterTest {

    @Test
    fun `stationary clamp zeroes low GPS jitter`() {
        assertEquals(0f, TelemetryMath.smoothSpeedKmh(0f, 1.9f), 0.01f)
        assertEquals(0f, TelemetryMath.smoothSpeedKmh(1.0f, 2.2f), 0.01f)
    }

    @Test
    fun `smooths acceleration smoothly`() {
        val step1 = TelemetryMath.smoothSpeedKmh(0f, 60f, alpha = 0.35f)
        assertEquals(21f, step1, 0.01f)
    }

    @Test
    fun `realtimeSpeedKmh delivers zero lag for ECU CAN and fast GNSS tracking`() {
        // ECU CAN speed must pass through directly with zero smoothing lag
        assertEquals(73f, TelemetryMath.realtimeSpeedKmh(40f, 73f, isFromEcu = true), 0.01f)
        assertEquals(0f, TelemetryMath.realtimeSpeedKmh(30f, 0f, isFromEcu = true), 0.01f)

        // GNSS rapid delta (>= 6 km/h) uses 0.85 responsiveness while clamping parked jitter < 2.3 km/h
        assertEquals(0f, TelemetryMath.realtimeSpeedKmh(0f, 2.1f, isFromEcu = false), 0.01f)
        assertEquals(51f, TelemetryMath.realtimeSpeedKmh(0f, 60f, isFromEcu = false), 0.01f)
    }

    @Test
    fun `evaluates speed alert thresholds accurately`() {
        assertEquals(SpeedAlertLevel.NORMAL, TelemetryMath.evaluateSpeedAlert(60f, 80))
        assertEquals(SpeedAlertLevel.WARNING, TelemetryMath.evaluateSpeedAlert(78f, 80))
        assertEquals(SpeedAlertLevel.OVERSPEED, TelemetryMath.evaluateSpeedAlert(88f, 80))
    }

    @Test
    fun `computes cardinal bearing and haversine distance`() {
        assertEquals("N", TelemetryMath.bearingToCardinal(5f))
        assertEquals("L", TelemetryMath.bearingToCardinal(90f))
        assertEquals("S", TelemetryMath.bearingToCardinal(182f))
        assertEquals("NO", TelemetryMath.bearingToCardinal(315f))

        val dist = TelemetryMath.haversineKm(-15.7939, -47.8828, -15.8039, -47.8828)
        assertTrue("Expected ~1.11 km per 0.01 deg lat, got $dist", dist in 1.05..1.18)
    }
}
