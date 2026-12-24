package com.centralis.launcher

import com.centralis.launcher.core.bt.BtCallState
import com.centralis.launcher.core.bt.TopwayBtBridge
import org.junit.Assert.assertEquals
import org.junit.Test

class BtBridgeParsingTest {
    @Test
    fun `topway call codes map to states`() {
        assertEquals(BtCallState.IDLE, BtCallState.fromTopway(0))
        assertEquals(BtCallState.INCOMING, BtCallState.fromTopway(1))
        assertEquals(BtCallState.ACTIVE, BtCallState.fromTopway(2))
        assertEquals(BtCallState.OUTGOING, BtCallState.fromTopway(3))
        assertEquals(BtCallState.OUTGOING, BtCallState.fromTopway(4))
        assertEquals(BtCallState.IDLE, BtCallState.fromTopway(99))
    }

    @Test
    fun `signal and battery normalise to five bars`() {
        assertEquals(-1, TopwayBtBridge.normalizeBars(-1))
        assertEquals(3, TopwayBtBridge.normalizeBars(3))
        assertEquals(5, TopwayBtBridge.normalizeBars(100))
        assertEquals(2, TopwayBtBridge.normalizeBars(40))
        assertEquals(0, TopwayBtBridge.normalizeBars(5 * 0))
    }

    @Test
    fun `id3 times normalise to milliseconds`() {
        assertEquals(0L, TopwayBtBridge.normalizeMs(0))
        assertEquals(185_000L, TopwayBtBridge.normalizeMs(185))
        assertEquals(185_000L, TopwayBtBridge.normalizeMs(185_000))
    }
}
