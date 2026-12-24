package com.centralis.launcher.core.media

import android.graphics.Bitmap
import com.centralis.launcher.core.bt.BtPhoneState
import com.centralis.launcher.core.bt.TopwayBtBridge
import com.centralis.launcher.core.radio.RadioSourceMode
import com.centralis.launcher.core.radio.RadioState
import com.centralis.launcher.core.radio.TopwayRadioProtocol
import java.util.Locale

enum class NowPlayingKind { BT_PHONE, RADIO, WEB_RADIO, EXTERNAL, NONE }

/** What the cockpit "now playing" card and top-bar chip show, whatever the audio source is. */
data class NowPlaying(
    val kind: NowPlayingKind = NowPlayingKind.NONE,
    val sourceLabel: String = "",
    val title: String = "Nada tocando",
    val subtitle: String = "Toque para escolher música ou rádio",
    val artworkUrl: String? = null,
    val artworkBitmap: Bitmap? = null,
    val isPlaying: Boolean = false,
    val progressPercent: Int = -1
)

object NowPlayingResolver {
    private const val PHONE_BT_PACKAGE = TopwayBtBridge.BT_PACKAGE

    /**
     * Priority: whatever is audibly playing wins (phone, other apps, then the radio);
     * when nothing plays, keep showing the last paused media so the card can resume it.
     */
    fun resolve(
        media: UnifiedMediaState,
        radio: RadioState,
        bt: BtPhoneState,
        externalAppLabel: (String) -> String
    ): NowPlaying {
        val phoneSession = media.source == MediaSourceKind.EXTERNAL && media.externalPackage == PHONE_BT_PACKAGE

        fun phone(playing: Boolean) = NowPlaying(
            kind = NowPlayingKind.BT_PHONE,
            sourceLabel = "CELULAR • BLUETOOTH" + if (bt.phoneName.isNotBlank()) " • ${bt.phoneName.uppercase(Locale.ROOT)}" else "",
            title = bt.trackTitle.ifBlank { media.title.takeUnless { it == PHONE_BT_PACKAGE || it.isBlank() } ?: "Música do celular" },
            subtitle = bt.trackArtist.ifBlank { if (bt.phoneName.isNotBlank()) bt.phoneName else "Áudio Bluetooth" },
            artworkBitmap = media.externalArtwork.takeIf { phoneSession },
            isPlaying = playing,
            progressPercent = if (bt.trackDurationMs > 0) ((bt.trackPositionMs * 100) / bt.trackDurationMs).toInt().coerceIn(0, 100) else -1
        )

        fun external() = NowPlaying(
            kind = NowPlayingKind.EXTERNAL,
            sourceLabel = externalAppLabel(media.externalPackage).uppercase(Locale.ROOT),
            title = media.title,
            subtitle = media.artist,
            artworkBitmap = media.externalArtwork,
            isPlaying = media.isPlaying
        )

        fun radio(): NowPlaying {
            val web = radio.sourceMode == RadioSourceMode.WEB_STREAM
            val freqText = if (radio.band.isAm) "${radio.currentAmKhz} kHz"
            else TopwayRadioProtocol.formatFrequency(radio.band, radio.currentFrequencyMhz)
            val station = radio.rdsPsName.ifBlank { radio.currentStationName }.trim()
            return NowPlaying(
                kind = if (web) NowPlayingKind.WEB_RADIO else NowPlayingKind.RADIO,
                sourceLabel = if (web) "WEB RÁDIO" else "RÁDIO ${radio.band.label} • $freqText",
                title = station.ifBlank { freqText },
                subtitle = radio.rdsRadioText.ifBlank { if (station.isBlank()) radio.band.label else freqText },
                isPlaying = radio.isPlaying
            )
        }

        return when {
            phoneSession && media.isPlaying -> phone(true)
            media.source == MediaSourceKind.EXTERNAL && media.isPlaying -> external()
            radio.isPlaying -> radio()
            // Nothing audible: show the most useful paused source.
            phoneSession -> phone(false)
            bt.connected && bt.hasTrack -> phone(false)
            media.source == MediaSourceKind.EXTERNAL -> external()
            radio.hardwareAvailable -> radio()
            else -> NowPlaying()
        }
    }
}
