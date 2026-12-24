package com.centralis.launcher.core.telemetry

/**
 * Ties our odometer to the ECU's own distance counter (PID 31: whole km driven since the fault
 * codes were last cleared). The counter keeps running while the head unit is off or the scanner is
 * reconnecting, so distance we failed to integrate from the speed signal is recovered from it.
 *
 * [odoKm] is what the odometer read when the counter was at [counterKm]. The anchor starts coarse
 * (the counter was somewhere inside that km) and becomes [exact] once the counter is seen turning
 * over, which is the moment it sits on a whole km.
 */
data class OdometerAnchor(val odoKm: Double, val counterKm: Int, val exact: Boolean = false) {

    data class Step(val odoKm: Double, val anchor: OdometerAnchor?)

    companion object {
        /** The counter stops at 65535 km; from there on it says nothing. */
        const val COUNTER_MAX = 65535
        /** Distance the car may cover between the counter turning over and us reading it. */
        const val POLL_SLACK_KM = 0.4

        /**
         * @param odoKm what our odometer reads now
         * @param lastSeen the counter at the previous reading, when that reading was recent
         * @return the odometer pulled inside what the counter allows, and the anchor to keep
         */
        fun step(odoKm: Double, anchor: OdometerAnchor?, lastSeen: Int?, counter: Int): Step {
            if (counter < 0 || counter >= COUNTER_MAX) return Step(odoKm, anchor)
            // No anchor yet, or the counter went back (codes cleared, battery off): start over.
            if (anchor == null || counter < anchor.counterKm) return Step(odoKm, OdometerAnchor(odoKm, counter))
            val expected = anchor.odoKm + (counter - anchor.counterKm)
            val turnedOver = lastSeen != null && counter == lastSeen + 1
            if (!anchor.exact) {
                val pulled = odoKm.coerceIn(expected - 1.0, expected + 1.0)
                return if (turnedOver) Step(pulled, OdometerAnchor(pulled, counter, exact = true)) else Step(pulled, anchor)
            }
            return Step(odoKm.coerceIn(expected, expected + if (turnedOver) POLL_SLACK_KM else 1.0), anchor)
        }
    }
}
