package com.centralis.launcher

import com.centralis.launcher.core.radio.RadioBand
import com.centralis.launcher.core.radio.TopwayRadioProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TopwayRadioProtocolTest {

    @Test
    fun `FM frequency converts to and from Topway raw units`() {
        assertEquals(9390, TopwayRadioProtocol.mhzToTwRaw(93.9f))
        assertEquals(8750, TopwayRadioProtocol.mhzToTwRaw(80.0f))
        assertEquals(10800, TopwayRadioProtocol.mhzToTwRaw(120.0f))
        assertEquals(100.9f, TopwayRadioProtocol.twRawToMhz(10090), 0.001f)
    }

    @Test
    fun `AM frequency is clamped to band`() {
        assertEquals(810, TopwayRadioProtocol.khzToTwRaw(810f))
        assertEquals(522, TopwayRadioProtocol.khzToTwRaw(100f))
        assertEquals(1710, TopwayRadioProtocol.khzToTwRaw(5000f))
    }

    @Test
    fun `status flags decode bit mask`() {
        val flags = TopwayRadioProtocol.parseStatusFlags(0x02 or 0x08)
        assertTrue(flags.stereoLocked)
        assertTrue(flags.locMode)
        assertFalse(flags.scanning)
        assertFalse(flags.stereoIndicator)
    }

    @Test
    fun `keypad input parses common driver formats`() {
        assertEquals(RadioBand.FM1 to 93.9f, TopwayRadioProtocol.parseDirectFrequencyInput("93.9", RadioBand.FM1))
        assertEquals(RadioBand.FM1 to 93.9f, TopwayRadioProtocol.parseDirectFrequencyInput("93,9", RadioBand.FM1))
        assertEquals(RadioBand.FM2 to 93.9f, TopwayRadioProtocol.parseDirectFrequencyInput("939", RadioBand.FM2))
        assertEquals(RadioBand.FM1 to 100.9f, TopwayRadioProtocol.parseDirectFrequencyInput("1009", RadioBand.FM1))
        assertEquals(RadioBand.AM to 810f, TopwayRadioProtocol.parseDirectFrequencyInput("810", RadioBand.AM))
        assertEquals(RadioBand.AM to 1190f, TopwayRadioProtocol.parseDirectFrequencyInput("1190", RadioBand.FM1))
        assertNull(TopwayRadioProtocol.parseDirectFrequencyInput("", RadioBand.FM1))
        assertNull(TopwayRadioProtocol.parseDirectFrequencyInput("abc", RadioBand.FM1))
        assertNull(TopwayRadioProtocol.parseDirectFrequencyInput("150.5", RadioBand.FM1))
    }

    @Test
    fun `format and station lookup`() {
        assertEquals("93.9 MHz", TopwayRadioProtocol.formatFrequency(RadioBand.FM1, 93.9f))
        assertEquals("810 kHz", TopwayRadioProtocol.formatFrequency(RadioBand.AM, 810f))
        assertEquals("Exemplo FM 1", TopwayRadioProtocol.lookupKnownStationName(88.1f))
        assertNull(TopwayRadioProtocol.lookupKnownStationName(87.7f))
    }
}
