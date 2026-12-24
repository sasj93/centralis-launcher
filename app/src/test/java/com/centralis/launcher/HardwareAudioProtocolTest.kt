package com.centralis.launcher

import com.centralis.launcher.core.audio.AudioChipFamily
import com.centralis.launcher.core.audio.AudioPresets
import com.centralis.launcher.core.audio.ChipProfile
import com.centralis.launcher.core.audio.HardwareAudioSync
import com.centralis.launcher.core.audio.McuAudioDecoder
import com.centralis.launcher.core.audio.McuAudioSnapshot
import com.centralis.launcher.core.audio.SpeedVolumeMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HardwareAudioProtocolTest {

    @Test
    fun `chip code is parsed like EQService`() {
        // split("-")[3].substring(3, 4) as hex
        assertEquals(3, McuAudioDecoder.chipCodeFromVersion("T100-MCU-V2-ABC3X-2025"))
        assertEquals(6, McuAudioDecoder.chipCodeFromVersion("a-b-c-0006"))
        assertEquals(10, McuAudioDecoder.chipCodeFromVersion("a-b-c-xyzA"))
        assertNull(McuAudioDecoder.chipCodeFromVersion("a-b-c"))
        assertNull(McuAudioDecoder.chipCodeFromVersion("a-b-c-xy"))
        assertNull(McuAudioDecoder.chipCodeFromVersion(null))
    }

    @Test
    fun `chip family routing matches EQActivity`() {
        assertEquals(AudioChipFamily.PT2313, AudioChipFamily.fromCode(3))
        assertEquals(AudioChipFamily.ROHM, AudioChipFamily.fromCode(6))
        assertEquals(AudioChipFamily.AK7604, AudioChipFamily.fromCode(8))
        assertEquals(AudioChipFamily.ASP3702, AudioChipFamily.fromCode(1))
        assertEquals(AudioChipFamily.UNKNOWN, AudioChipFamily.fromCode(null))
        assertNull(ChipProfile.forFamily(AudioChipFamily.AK7604))
        assertNull(ChipProfile.forFamily(AudioChipFamily.UNKNOWN))
    }

    @Test
    fun `PT2313 writes are clamped and unknown subcommands refused`() {
        val p = ChipProfile.PT2313
        assertEquals(11 to 6, p.encodeWrite(11, 99))
        assertEquals(22 to 0, p.encodeWrite(22, -5))
        assertEquals(6 to 18, p.encodeWrite(6, 40))
        assertEquals(0 to 0, p.encodeWrite(0, -1))
        assertNull(p.encodeWrite(4, 1))     // sub 4 unknown on PT2313
        assertNull(p.encodeWrite(23, 3))
        assertNull(p.encodeWrite(255, 0))   // query is never a "value" write
        assertNull(p.encodeWrite(33, 0))    // ROHM reset command
        // loudness snaps to the factory toggle values {0, 2}
        assertEquals(5 to 2, p.encodeWrite(5, 3))
        assertEquals(5 to 0, p.encodeWrite(5, 0))
    }

    @Test
    fun `ASP3702 band frequency selector and sub are bounded`() {
        val p = ChipProfile.ASP3702
        assertEquals(8 to 3, p.encodeWrite(8, 7))
        assertEquals(1 to 14, p.encodeWrite(1, 20))
        assertEquals(4 to 0, p.encodeWrite(4, -3))
        assertNull(p.encodeWrite(12, 2)) // Q is not touched
        assertEquals(5 to 3, p.encodeWrite(5, 9))
    }

    @Test
    fun `ROHM only exposes zone and sub gain`() {
        val p = ChipProfile.ROHM
        assertEquals(42 to 9, p.encodeWrite(42, 9))
        assertEquals(43 to 18, p.encodeWrite(43, 30))
        assertEquals(34 to 14, p.encodeWrite(34, 15))
        assertNull(p.encodeWrite(1, 14))
        assertNull(p.encodeWrite(0, 1))
        assertNull(p.encodeWrite(36, 1))
    }

    @Test
    fun `band db mapping uses factory flat point`() {
        val b = ChipProfile.PT2313.bands.first()
        assertEquals(60, b.freqHz)
        assertEquals(-3, b.minDb)
        assertEquals(3, b.maxDb)
        assertEquals(3, b.dbToRaw(0))
        assertEquals(6, b.dbToRaw(10))
        assertEquals(-3, b.rawToDb(0))
        assertEquals(12, ChipProfile.PT2313.bands.size)
        assertEquals((11..22).toList(), ChipProfile.PT2313.bands.map { it.sub })
    }

    @Test
    fun `snapshot decodes unsigned bytes by subcommand index`() {
        val bytes = ByteArray(23) { 3 }
        bytes[0] = 0; bytes[5] = 2; bytes[6] = 9; bytes[7] = 18; bytes[11] = 6
        val s = McuAudioSnapshot.fromBytes(bytes)
        assertEquals(0, s[0])
        assertEquals(18, s[7])
        assertEquals(6, s[11])
        assertNull(s[40])
        assertEquals(200, McuAudioSnapshot.fromBytes(byteArrayOf(200.toByte()))[0])
    }

    @Test
    fun `volume event decodes mute bit and max`() {
        val v = McuAudioDecoder.decodeVolume(12 or Int.MIN_VALUE, 30)
        assertEquals(12, v.level)
        assertEquals(30, v.max)
        assertTrue(v.muted)
        val w = McuAudioDecoder.decodeVolume(40, 0)
        assertEquals(30, w.max)
        assertEquals(30, w.level)
        assertFalse(w.muted)
    }

    @Test
    fun `presets produce custom mode and clamped band values`() {
        val p = ChipProfile.PT2313
        val flat = AudioPresets.targetsFor(p, AudioPresets.FLAT)
        assertEquals(0, flat[0])
        (11..22).forEach { assertEquals(3, flat[it]) }
        assertEquals(0, flat[5])
        assertNull(flat[6]) // fader untouched
        AudioPresets.ALL.forEach { preset ->
            AudioPresets.targetsFor(p, preset).forEach { (sub, v) -> assertEquals(sub to v, p.encodeWrite(sub, v)) }
            AudioPresets.targetsFor(ChipProfile.ASP3702, preset).forEach { (sub, v) ->
                assertEquals(sub to v, ChipProfile.ASP3702.encodeWrite(sub, v))
            }
        }
        val bass = AudioPresets.targetsFor(p, AudioPresets.BASS)
        assertEquals(6, bass[11]) // +3 at 60 Hz
        assertEquals(2, bass[5])  // loudness on
        val aspBass = AudioPresets.targetsFor(ChipProfile.ASP3702, AudioPresets.BASS)
        assertEquals(16, aspBass[0])
        assertEquals(9, aspBass[4]) // sub default 7 + 2
    }

    @Test
    fun `sync only writes differences in safe order`() {
        val p = ChipProfile.PT2313
        val reported = McuAudioSnapshot.fromBytes(ByteArray(23) { 3 }.also { it[0] = 2; it[5] = 0; it[6] = 9; it[7] = 9 })
        val desired = mapOf(11 to 3, 12 to 5, 0 to 0, 6 to 9, 99 to 1, 5 to 2)
        val writes = HardwareAudioSync.pendingWrites(p, desired, reported)
        assertEquals(listOf(0 to 0, 12 to 5, 5 to 2), writes)
        assertTrue(HardwareAudioSync.pendingWrites(p, mapOf(11 to 3), reported).isEmpty())
    }

    @Test
    fun `settings serialize round trip`() {
        val m = mapOf(0 to 0, 11 to 3, 22 to 6, 7 to 9)
        assertEquals(m, HardwareAudioSync.deserialize(HardwareAudioSync.serialize(m)))
        assertEquals(mapOf(1 to 2), HardwareAudioSync.deserialize("1:2,x:3,4:,300:1"))
        assertTrue(HardwareAudioSync.deserialize(null).isEmpty())
    }

    @Test
    fun `speed volume adds one step per 20 kmh above 40 up to 4`() {
        assertEquals(0, SpeedVolumeMath.rawBoost(30f, 2))
        assertEquals(0, SpeedVolumeMath.rawBoost(55f, 2))
        assertEquals(1, SpeedVolumeMath.rawBoost(61f, 2))
        assertEquals(2, SpeedVolumeMath.rawBoost(80f, 2))
        assertEquals(4, SpeedVolumeMath.rawBoost(200f, 2))
        assertEquals(1, SpeedVolumeMath.rawBoost(71f, 1))
        assertEquals(2, SpeedVolumeMath.rawBoost(71f, 3))
    }

    @Test
    fun `speed volume hysteresis and ramp`() {
        // at 2 steps (80 km/h) we only drop to 1 once below 76 km/h
        assertEquals(2, SpeedVolumeMath.targetBoost(78f, 2, 2))
        assertEquals(1, SpeedVolumeMath.targetBoost(75f, 2, 2))
        assertEquals(3, SpeedVolumeMath.targetBoost(100f, 2, 1))
        assertEquals(2, SpeedVolumeMath.stepToward(1, 4))
        assertEquals(3, SpeedVolumeMath.stepToward(4, 0))
        assertEquals(2, SpeedVolumeMath.stepToward(2, 2))
    }

    @Test
    fun `speed volume never exceeds cap`() {
        assertEquals(24, SpeedVolumeMath.cap(30))
        assertEquals(14, SpeedVolumeMath.level(10, 4, 30))
        assertEquals(24, SpeedVolumeMath.level(22, 4, 30))
        assertEquals(27, SpeedVolumeMath.level(27, 4, 30)) // user above cap: untouched, never lowered
        assertEquals(10, SpeedVolumeMath.level(10, 0, 30))
    }
}
