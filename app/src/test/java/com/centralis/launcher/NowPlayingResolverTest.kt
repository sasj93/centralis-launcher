package com.centralis.launcher

import com.centralis.launcher.core.bt.BtPhoneState
import com.centralis.launcher.core.media.MediaSourceKind
import com.centralis.launcher.core.media.NowPlayingKind
import com.centralis.launcher.core.media.NowPlayingResolver
import com.centralis.launcher.core.media.UnifiedMediaState
import com.centralis.launcher.core.radio.RadioSourceMode
import com.centralis.launcher.core.radio.RadioState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NowPlayingResolverTest {
    private val label: (String) -> String = { it }
    private val hwRadio = RadioState(sourceMode = RadioSourceMode.HARDWARE_FM_AM, hardwareAvailable = true, currentFrequencyMhz = 95.5f, rdsPsName = "O POVO")

    @Test
    fun `playing radio shows station and frequency`() {
        val np = NowPlayingResolver.resolve(UnifiedMediaState(), hwRadio.copy(isPlaying = true), BtPhoneState(), label)
        assertEquals(NowPlayingKind.RADIO, np.kind)
        assertEquals("O POVO", np.title)
        assertTrue(np.sourceLabel.contains("95.5"))
    }

    @Test
    fun `phone bluetooth session uses id3 instead of package name`() {
        val media = UnifiedMediaState(source = MediaSourceKind.EXTERNAL, title = "com.tw.bt", isPlaying = true, externalPackage = "com.tw.bt")
        val bt = BtPhoneState(connected = true, phoneName = "Celular", trackTitle = "Another Day", trackArtist = "Phil Collins")
        val np = NowPlayingResolver.resolve(media, hwRadio, bt, label)
        assertEquals(NowPlayingKind.BT_PHONE, np.kind)
        assertEquals("Another Day", np.title)
        assertEquals("Phil Collins", np.subtitle)
    }

    @Test
    fun `phone session without id3 never shows the package name`() {
        val media = UnifiedMediaState(source = MediaSourceKind.EXTERNAL, title = "com.tw.bt", isPlaying = true, externalPackage = "com.tw.bt")
        val np = NowPlayingResolver.resolve(media, hwRadio, BtPhoneState(), label)
        assertEquals("Música do celular", np.title)
    }

    @Test
    fun `playing external player wins over paused radio`() {
        val media = UnifiedMediaState(source = MediaSourceKind.EXTERNAL, title = "Toxicity", isPlaying = true)
        val np = NowPlayingResolver.resolve(media, hwRadio, BtPhoneState(), label)
        assertEquals(NowPlayingKind.EXTERNAL, np.kind)
    }
}
