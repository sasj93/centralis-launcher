package com.centralis.launcher.core.radio

import com.centralis.launcher.core.OwnerDefaults
import android.content.Context
import kotlinx.coroutines.delay
import android.os.SystemClock
import android.media.AudioManager
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.roundToInt

enum class RadioSourceMode {
    HARDWARE_FM_AM,
    WEB_STREAM
}

data class RadioStation(
    val id: String,
    val frequencyMhz: Float,
    val name: String,
    val genre: String,
    val streamUrl: String = ""
)

data class RadioState(
    val sourceMode: RadioSourceMode = RadioSourceMode.WEB_STREAM,
    val hardwareAvailable: Boolean = false,
    val hardwareStatus: String = "Verificando sintonizador...",
    val band: RadioBand = RadioBand.FM1,
    val currentFrequencyMhz: Float = RadioDirectory.defaultFm1[2],
    val currentAmKhz: Int = OwnerDefaults.presetsAm[2].toInt(),
    val currentStationName: String = RadioDirectory.nameFor(false, RadioDirectory.defaultFm1[2]).orEmpty(),
    val rdsText: String = "Sintonizador Automotivo • FM / AM / Web",
    val rdsPsName: String = "",
    val rdsRadioText: String = "",
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isStereo: Boolean = true,
    val isScanning: Boolean = false,
    val isLocMode: Boolean = false,
    val rdsAfEnabled: Boolean = false,
    val rdsTaEnabled: Boolean = false,
    val signalLevel: Int = 4,
    val isMuted: Boolean = false,
    val activePresetIndex: Int = 2,
    val presets: List<RadioStation> = defaultFm1Presets(),
    val bankPresets: Map<RadioBand, List<RadioStation>> = defaultBankPresets(),
    val webPresets: List<RadioStation> = defaultWebPresets()
)

private fun stationsFromDirectory(prefix: String, bank: String, freqs: List<Float>) = freqs.mapIndexed { i, f ->
    RadioStation("${prefix}_$i", f, RadioDirectory.nameFor(false, f) ?: String.format(Locale.US, "%.1f FM", f), bank)
}

private fun defaultFm1Presets() = stationsFromDirectory("fm1", "FM1", RadioDirectory.defaultFm1)

private fun defaultFm2Presets() = stationsFromDirectory("fm2", "FM2", RadioDirectory.defaultFm2)

private fun defaultAmPresets() = OwnerDefaults.presetsAm.mapIndexed { i, k ->
    RadioStation("am_$i", k, RadioDirectory.nameFor(true, k) ?: "AM ${k.roundToInt()}", "AM")
}

private fun defaultBankPresets(): Map<RadioBand, List<RadioStation>> = mapOf(
    RadioBand.FM1 to defaultFm1Presets(),
    RadioBand.FM2 to defaultFm2Presets(),
    RadioBand.AM to defaultAmPresets()
)

private fun defaultWebPresets() = listOf(
    RadioStation("web_0", 89.1f, "Jovem Pan Web", "Notícias & Pop", "https://stream.zeno.fm/49y378c5gzzuv"),
    RadioStation("web_1", 93.9f, "Antena 1", "Adulto Contemporâneo", "https://antenaone.crossradio.com.br/stream/1;"),
    RadioStation("web_2", 97.7f, "Mix FM Web", "Pop / Hits", "https://playerservices.streamtheworld.com/api/livestream-redirect/MIXFM_SAOPAULO.mp3"),
    RadioStation("web_3", 100.9f, "89 Rock", "Rock Clássico", "https://playerservices.streamtheworld.com/api/livestream-redirect/RADIO_89FM_ADP.aac"),
    RadioStation("web_4", 102.1f, "Kiss FM", "Classic Rock", "https://playerservices.streamtheworld.com/api/livestream-redirect/KISSFM_SP.mp3"),
    RadioStation("web_5", 105.1f, "Alpha FM", "Lounge & MPB", "https://playerservices.streamtheworld.com/api/livestream-redirect/ALPHAFM_ADP.aac")
)

private const val TUNE_INTERVAL_MS = 110L
private const val ACCEPT_TUNER_PRESET_MEMORY = false

@Singleton
class CarRadioEngine @Inject constructor(
    @ApplicationContext private val context: Context
) : TopwayRadioBridge.Listener {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = context.getSharedPreferences("centralis_radio_presets", Context.MODE_PRIVATE)
    private var exoPlayer: ExoPlayer? = null

    private val bridge = TopwayRadioBridge(this)

    private val _state = MutableStateFlow(buildInitialState())
    val state: StateFlow<RadioState> = _state.asStateFlow()

    init {
        ensureHardwareConnected()
        // Remember the dial (band + frequency) so the car comes back on the same station.
        scope.launch {
            _state.collect { st ->
                val key = "${st.band.name}|${st.currentFrequencyMhz}|${st.currentAmKhz}"
                if (key != lastSavedDial) {
                    lastSavedDial = key
                    prefs.edit()
                        .putString("last_band", st.band.name)
                        .putFloat("last_fm", st.currentFrequencyMhz)
                        .putInt("last_am", st.currentAmKhz)
                        .apply()
                }
            }
        }
    }

    @Volatile private var lastSavedDial = ""

    /**
     * Turns the FM/AM tuner back on, on the last station listened to (ignition on / boot).
     * Waits for the MCU tuner to answer; does nothing without the hardware.
     */
    fun resumeLastStation() {
        scope.launch {
            ensureHardwareConnected()
            var waited = 0
            while (!_state.value.hardwareAvailable && waited < 12_000) {
                kotlinx.coroutines.delay(300); waited += 300
            }
            if (!_state.value.hardwareAvailable) return@launch
            val st = _state.value
            val freq = if (st.band.isAm) st.currentAmKhz.toFloat() else st.currentFrequencyMhz
            kotlinx.coroutines.withContext(Dispatchers.Main) {
                switchSourceMode(RadioSourceMode.HARDWARE_FM_AM)
                tuneFrequency(freq)
                activateRadio()
            }
        }
    }

    private fun buildInitialState(): RadioState {
        // v2: presets owned by Centralis and named from the station directory. Older banks had
        // wrong names and were overwritten by the tuner's own memory (87.5 x3), so reset them once.
        if (prefs.getInt("preset_schema", 0) < 2) {
            prefs.edit()
                .remove("bank_FM1_json").remove("bank_FM2_json").remove("bank_AM_json")
                .putInt("preset_schema", 2)
                .apply()
        }
        val banks = mapOf(
            RadioBand.FM1 to loadBandPresets(RadioBand.FM1, defaultFm1Presets()),
            RadioBand.FM2 to loadBandPresets(RadioBand.FM2, defaultFm2Presets()),
            RadioBand.AM to loadBandPresets(RadioBand.AM, defaultAmPresets())
        )
        val webs = loadWebPresets()
        val lastBand = prefs.getString("last_band", null)?.let { n -> RadioBand.entries.firstOrNull { it.name == n } }
        if (lastBand != null) {
            val fm = prefs.getFloat("last_fm", RadioDirectory.defaultFm1[2])
            val am = prefs.getInt("last_am", OwnerDefaults.presetsAm[2].toInt())
            val bank = banks[lastBand].orEmpty()
            val value = if (lastBand.isAm) am.toFloat() else fm
            return RadioState(
                bankPresets = banks,
                webPresets = webs,
                band = lastBand,
                presets = bank,
                currentFrequencyMhz = fm,
                currentAmKhz = am,
                currentStationName = RadioDirectory.nameFor(lastBand.isAm, value)
                    ?: TopwayRadioProtocol.formatFrequency(lastBand, value)
            )
        }
        val initialPresets = banks[RadioBand.FM1].orEmpty()
        return RadioState(
            bankPresets = banks,
            webPresets = webs,
            presets = initialPresets,
            currentFrequencyMhz = initialPresets.getOrNull(2)?.frequencyMhz ?: RadioDirectory.defaultFm1[2],
            currentStationName = initialPresets.getOrNull(2)?.name.orEmpty()
        )
    }

    fun ensureHardwareConnected() {
        if (bridge.isHardwareConnected) return
        scope.launch {
            bridge.connect()
        }
    }

    fun activateRadio() {
        ensureHardwareConnected()
        val st = _state.value
        if (st.hardwareAvailable && st.sourceMode == RadioSourceMode.HARDWARE_FM_AM) {
            pauseWebPlayerOnly()
            requestAudioFocusForHardware()
            bridge.activateAudio()
            _state.update { it.copy(isPlaying = true, isMuted = false) }
        }
    }

    private val _auxActive = MutableStateFlow(false)
    /** The AUX (P2 cable) input is the audio source. The unit cannot sense the plug: it is chosen. */
    val auxActive: StateFlow<Boolean> = _auxActive.asStateFlow()

    fun setAux(on: Boolean): Boolean {
        if (on == _auxActive.value) return true
        if (!bridge.isHardwareConnected) return false
        if (on) {
            deactivateHardwareAudio()            // radio off, and tells the UI nothing else is playing
            bridge.activateAux()
            _auxActive.value = true
        } else releaseAux()
        return true
    }

    private fun releaseAux() {
        if (!_auxActive.value) return
        bridge.deactivateAux()
        _auxActive.value = false
    }

    fun deactivateHardwareAudio() {
        releaseAux()
        hwAudioActive = false
        if (bridge.isHardwareConnected) {
            bridge.deactivateAudio()
        }
        _state.update {
            if (it.sourceMode == RadioSourceMode.HARDWARE_FM_AM) {
                it.copy(isPlaying = false, isScanning = false)
            } else {
                it
            }
        }
    }

    fun switchSourceMode(mode: RadioSourceMode) {
        if (mode == RadioSourceMode.HARDWARE_FM_AM && !_state.value.hardwareAvailable) {
            ensureHardwareConnected()
        }
        if (mode == RadioSourceMode.HARDWARE_FM_AM) {
            pauseWebPlayerOnly()
            requestAudioFocusForHardware()
            if (bridge.isHardwareConnected) {
                bridge.activateAudio()
                bridge.setBand(_state.value.band)
            }
            val curBand = _state.value.band
            val bank = _state.value.bankPresets[curBand].orEmpty()
            val curVal = if (curBand.isAm) _state.value.currentAmKhz.toFloat() else _state.value.currentFrequencyMhz
            val match = findMatchingPreset(bank, curVal, curBand.isAm)
            _state.update {
                it.copy(
                    sourceMode = RadioSourceMode.HARDWARE_FM_AM,
                    presets = bank,
                    isPlaying = bridge.isHardwareConnected,
                    isMuted = false,
                    isBuffering = false,
                    currentStationName = resolveStationLabel(curBand, curVal, it.rdsPsName, match),
                    rdsText = buildStatusSubtitle(it.copy(sourceMode = RadioSourceMode.HARDWARE_FM_AM))
                )
            }
        } else {
            if (bridge.isHardwareConnected) {
                bridge.deactivateAudio()
            }
            val webs = _state.value.webPresets
            _state.update {
                it.copy(
                    sourceMode = RadioSourceMode.WEB_STREAM,
                    presets = webs,
                    isPlaying = false,
                    isScanning = false,
                    currentStationName = webs.firstOrNull()?.name ?: "Web Rádio",
                    rdsText = "Streaming Web Rádio • Pronto"
                )
            }
        }
    }

    fun selectBand(band: RadioBand) {
        val bank = _state.value.bankPresets[band].orEmpty()
        if (_state.value.hardwareAvailable && _state.value.sourceMode != RadioSourceMode.HARDWARE_FM_AM) {
            switchSourceMode(RadioSourceMode.HARDWARE_FM_AM)
        }
        if (bridge.isHardwareConnected) {
            pauseWebPlayerOnly()
            requestAudioFocusForHardware()
            bridge.activateAudio()
            bridge.setBand(band)
        }
        val firstFreq = bank.firstOrNull()?.frequencyMhz ?: if (band.isAm) OwnerDefaults.presetsAm[2] else RadioDirectory.defaultFm1[2]
        _state.update {
            it.copy(
                sourceMode = if (it.hardwareAvailable) RadioSourceMode.HARDWARE_FM_AM else it.sourceMode,
                band = band,
                presets = bank,
                currentFrequencyMhz = if (band.isAm) it.currentFrequencyMhz else firstFreq,
                currentAmKhz = if (band.isAm) firstFreq.roundToInt() else it.currentAmKhz,
                isPlaying = if (bridge.isHardwareConnected) true else it.isPlaying,
                isMuted = false,
                rdsPsName = "",
                rdsRadioText = "",
                currentStationName = bank.firstOrNull()?.name ?: TopwayRadioProtocol.formatFrequency(band, firstFreq)
            )
        }
    }

    fun tuneFrequency(freqValue: Float) {
        val cur = _state.value
        if (cur.sourceMode == RadioSourceMode.WEB_STREAM) {
            val clamped = ((freqValue * 10f).toInt() / 10f).coerceIn(87.5f, 108.0f)
            val matched = findMatchingPreset(cur.webPresets, clamped, isAm = false)
            _state.update {
                it.copy(
                    currentFrequencyMhz = clamped,
                    currentStationName = matched?.name ?: String.format(Locale.US, "%.1f MHz", clamped),
                    rdsText = matched?.genre ?: "Web Rádio • Toque em um preset"
                )
            }
            return
        }

        val band = cur.band
        val clamped = if (band.isAm) {
            freqValue.roundToInt().coerceIn(530, 1710).toFloat()
        } else {
            ((freqValue * 10f).roundToInt() / 10f).coerceIn(87.5f, 108.0f)
        }
        if (bridge.isHardwareConnected) {
            ensureHardwareAudio()
            markEchoWindow(clamped)
            sendTuneThrottled(band, clamped)
        }
        val bank = cur.bankPresets[band].orEmpty()
        val match = findMatchingPreset(bank, clamped, band.isAm)
        val matchIdx = if (match != null) bank.indexOf(match) else -1
        _state.update {
            it.copy(
                currentFrequencyMhz = if (band.isAm) it.currentFrequencyMhz else clamped,
                currentAmKhz = if (band.isAm) clamped.roundToInt() else it.currentAmKhz,
                activePresetIndex = matchIdx,
                isPlaying = if (bridge.isHardwareConnected) true else it.isPlaying,
                isMuted = false,
                rdsPsName = "",
                currentStationName = resolveStationLabel(band, clamped, "", match),
                rdsText = if (bridge.isHardwareConnected) "Hardware FM/AM • Sintonia Direta" else "Sintonia Manual"
            )
        }
    }

    fun stepDown() {
        val cur = _state.value
        if (cur.sourceMode == RadioSourceMode.HARDWARE_FM_AM && bridge.isHardwareConnected) {
            bridge.activateAudio()
            bridge.stepDown()
            return
        }
        val delta = if (cur.band.isAm && cur.sourceMode == RadioSourceMode.HARDWARE_FM_AM) -10f else -0.1f
        val base = if (cur.band.isAm && cur.sourceMode == RadioSourceMode.HARDWARE_FM_AM) cur.currentAmKhz.toFloat() else cur.currentFrequencyMhz
        tuneFrequency(base + delta)
    }

    fun stepUp() {
        val cur = _state.value
        if (cur.sourceMode == RadioSourceMode.HARDWARE_FM_AM && bridge.isHardwareConnected) {
            bridge.activateAudio()
            bridge.stepUp()
            return
        }
        val delta = if (cur.band.isAm && cur.sourceMode == RadioSourceMode.HARDWARE_FM_AM) 10f else 0.1f
        val base = if (cur.band.isAm && cur.sourceMode == RadioSourceMode.HARDWARE_FM_AM) cur.currentAmKhz.toFloat() else cur.currentFrequencyMhz
        tuneFrequency(base + delta)
    }

    // Legacy compatibility helper
    fun stepFrequency(deltaMhz: Float) {
        if (deltaMhz < 0f) stepDown() else stepUp()
    }

    fun seekPrev() {
        val cur = _state.value
        if (cur.sourceMode == RadioSourceMode.HARDWARE_FM_AM && bridge.isHardwareConnected) {
            pauseWebPlayerOnly()
            requestAudioFocusForHardware()
            bridge.activateAudio()
            bridge.seekPrev()
            _state.update { it.copy(isPlaying = true, isMuted = false, rdsText = "Buscando estação anterior...") }
        } else {
            stepDown()
        }
    }

    fun seekNext() {
        val cur = _state.value
        if (cur.sourceMode == RadioSourceMode.HARDWARE_FM_AM && bridge.isHardwareConnected) {
            pauseWebPlayerOnly()
            requestAudioFocusForHardware()
            bridge.activateAudio()
            bridge.seekNext()
            _state.update { it.copy(isPlaying = true, isMuted = false, rdsText = "Buscando próxima estação...") }
        } else {
            stepUp()
        }
    }

    fun toggleAutoScan() {
        if (!bridge.isHardwareConnected) return
        if (_state.value.sourceMode != RadioSourceMode.HARDWARE_FM_AM) {
            switchSourceMode(RadioSourceMode.HARDWARE_FM_AM)
        }
        pauseWebPlayerOnly()
        requestAudioFocusForHardware()
        bridge.activateAudio()
        bridge.startAutoScan()
        _state.update {
            it.copy(
                isScanning = !it.isScanning,
                isPlaying = true,
                rdsText = "Varredura automática (Auto-Scan / AS)..."
            )
        }
    }

    fun toggleLoc() {
        val next = !_state.value.isLocMode
        if (bridge.isHardwareConnected) {
            bridge.setLocMode(next)
        }
        _state.update {
            it.copy(
                isLocMode = next,
                rdsText = if (next) "Sensibilidade LOC (Estações locais fortes)" else "Sensibilidade DX (Longo alcance)"
            )
        }
    }

    fun toggleRdsAf() {
        val next = !_state.value.rdsAfEnabled
        if (bridge.isHardwareConnected) bridge.setRdsAf(next)
        _state.update { it.copy(rdsAfEnabled = next) }
    }

    fun toggleRdsTa() {
        val next = !_state.value.rdsTaEnabled
        if (bridge.isHardwareConnected) bridge.setRdsTa(next)
        _state.update { it.copy(rdsTaEnabled = next) }
    }

    fun tuneDirectString(input: String): Boolean {
        val parsed = TopwayRadioProtocol.parseDirectFrequencyInput(input, _state.value.band) ?: return false
        val (targetBand, value) = parsed
        if (targetBand != _state.value.band && _state.value.sourceMode == RadioSourceMode.HARDWARE_FM_AM) {
            selectBand(targetBand)
        }
        tuneFrequency(value)
        return true
    }

    fun selectPresetSlot(slotIndex: Int) {
        val cur = _state.value
        val list = cur.presets
        val station = list.getOrNull(slotIndex) ?: return
        if (cur.sourceMode == RadioSourceMode.WEB_STREAM) {
            selectPreset(station)
            return
        }

        if (bridge.isHardwareConnected) {
            ensureHardwareAudio()
            markEchoWindow(station.frequencyMhz)
            bridge.tuneDirect(cur.band, station.frequencyMhz)
        }
        _state.update {
            it.copy(
                activePresetIndex = slotIndex,
                currentFrequencyMhz = if (cur.band.isAm) it.currentFrequencyMhz else station.frequencyMhz,
                currentAmKhz = if (cur.band.isAm) station.frequencyMhz.roundToInt() else it.currentAmKhz,
                currentStationName = station.name,
                isPlaying = if (bridge.isHardwareConnected) true else it.isPlaying,
                isMuted = false,
                rdsText = if (bridge.isHardwareConnected) "${cur.band.label} P${slotIndex + 1} • Hardware Ativo" else "${cur.band.label} P${slotIndex + 1}"
            )
        }
    }

    fun selectPreset(station: RadioStation) {
        if (_state.value.sourceMode == RadioSourceMode.HARDWARE_FM_AM) {
            val idx = _state.value.presets.indexOfFirst { it.id == station.id }
            if (idx >= 0) {
                selectPresetSlot(idx)
            } else {
                tuneFrequency(station.frequencyMhz)
            }
            return
        }
        val idx = _state.value.presets.indexOfFirst { it.id == station.id }
        _state.update {
            it.copy(
                activePresetIndex = idx,
                currentFrequencyMhz = station.frequencyMhz,
                currentStationName = station.name,
                rdsText = "${station.genre} • Ao vivo"
            )
        }
        if (station.streamUrl.isNotBlank()) {
            playStream(station.streamUrl)
        }
    }

    fun togglePlayPause() {
        val cur = _state.value
        if (cur.sourceMode == RadioSourceMode.HARDWARE_FM_AM) {
            if (cur.isPlaying && !cur.isMuted) {
                bridge.deactivateAudio()
                _state.update { it.copy(isPlaying = false, isMuted = true, rdsText = "Rádio em mudo") }
            } else {
                pauseWebPlayerOnly()
                requestAudioFocusForHardware()
                if (bridge.isHardwareConnected) {
                    bridge.activateAudio()
                    val freq = if (cur.band.isAm) cur.currentAmKhz.toFloat() else cur.currentFrequencyMhz
                    bridge.tuneDirect(cur.band, freq)
                }
                _state.update {
                    it.copy(
                        isPlaying = bridge.isHardwareConnected,
                        isMuted = false,
                        rdsText = if (bridge.isHardwareConnected) "Sintonizador Topway Ativo" else "Hardware Topway indisponível (use Web Rádio)"
                    )
                }
            }
            return
        }

        val player = exoPlayer
        if (player != null && player.isPlaying) {
            player.pause()
            _state.update { it.copy(isPlaying = false, isBuffering = false) }
            return
        }
        val currentFreq = cur.currentFrequencyMhz
        val preset = cur.webPresets.firstOrNull {
            abs(it.frequencyMhz - currentFreq) < 0.15f
        } ?: cur.webPresets.firstOrNull()
        if (preset != null && preset.streamUrl.isNotBlank()) {
            playStream(preset.streamUrl)
        }
    }

    fun saveCurrentToSlot(slotIndex: Int, customName: String = "") {
        val cur = _state.value
        if (cur.sourceMode == RadioSourceMode.WEB_STREAM) {
            saveCurrentAsPreset(slotIndex, customName, cur.webPresets.getOrNull(slotIndex)?.streamUrl ?: "")
            return
        }
        val band = cur.band
        val bank = cur.bankPresets[band].orEmpty().toMutableList()
        if (slotIndex !in bank.indices) return

        val freqVal = if (band.isAm) cur.currentAmKhz.toFloat() else cur.currentFrequencyMhz
        val resolvedName = customName.trim().ifBlank {
            cur.rdsPsName.ifBlank {
                if (!band.isAm) {
                    stationNameFor(false, freqVal)
                        ?: String.format(Locale.US, "%.1f FM", freqVal)
                } else {
                    "${freqVal.roundToInt()} AM"
                }
            }
        }
        bank[slotIndex] = RadioStation(
            id = "${band.name.lowercase(Locale.US)}_$slotIndex",
            frequencyMhz = freqVal,
            name = resolvedName,
            genre = band.label
        )
        persistBandPresets(band, bank)
        if (bridge.isHardwareConnected) {
            bridge.savePresetSlot(slotIndex)
        }

        val newBanks = cur.bankPresets.toMutableMap().apply { put(band, bank) }
        _state.update {
            it.copy(
                bankPresets = newBanks,
                presets = bank,
                activePresetIndex = slotIndex,
                currentStationName = resolvedName,
                rdsText = "Salvo em ${band.label} P${slotIndex + 1}: $resolvedName"
            )
        }
    }

    fun renamePresetSlot(slotIndex: Int, newName: String) {
        val clean = newName.trim()
        if (clean.isBlank()) return
        val cur = _state.value
        if (cur.sourceMode == RadioSourceMode.WEB_STREAM) {
            val list = cur.webPresets.toMutableList()
            if (slotIndex !in list.indices) return
            list[slotIndex] = list[slotIndex].copy(name = clean)
            persistWebPresets(list)
            _state.update {
                it.copy(
                    webPresets = list,
                    presets = list,
                    currentStationName = if (it.activePresetIndex == slotIndex) clean else it.currentStationName
                )
            }
            return
        }

        val band = cur.band
        val bank = cur.bankPresets[band].orEmpty().toMutableList()
        if (slotIndex !in bank.indices) return
        bank[slotIndex] = bank[slotIndex].copy(name = clean)
        persistBandPresets(band, bank)
        val newBanks = cur.bankPresets.toMutableMap().apply { put(band, bank) }
        _state.update {
            it.copy(
                bankPresets = newBanks,
                presets = bank,
                currentStationName = if (it.activePresetIndex == slotIndex) clean else it.currentStationName
            )
        }
    }

    fun saveCurrentAsPreset(slotIndex: Int, name: String, streamUrl: String) {
        val cur = _state.value
        val updated = cur.webPresets.toMutableList()
        if (slotIndex in updated.indices) {
            updated[slotIndex] = RadioStation(
                id = updated[slotIndex].id,
                frequencyMhz = cur.currentFrequencyMhz,
                name = name.ifBlank { String.format(Locale.US, "%.1f FM", cur.currentFrequencyMhz) },
                genre = "Personalizada",
                streamUrl = streamUrl.trim()
            )
            persistWebPresets(updated)
            _state.update {
                it.copy(
                    webPresets = updated,
                    presets = if (it.sourceMode == RadioSourceMode.WEB_STREAM) updated else it.presets,
                    currentStationName = updated[slotIndex].name
                )
            }
        }
    }

    // --- TopwayRadioBridge.Listener callbacks (from HandlerThread) ---

    override fun onHardwareAvailabilityChanged(available: Boolean, status: String) {
        _state.update { cur ->
            val nextMode = if (available) RadioSourceMode.HARDWARE_FM_AM else cur.sourceMode
            val activeList = if (nextMode == RadioSourceMode.HARDWARE_FM_AM) {
                cur.bankPresets[cur.band].orEmpty()
            } else {
                cur.webPresets
            }
            cur.copy(
                hardwareAvailable = available,
                hardwareStatus = status,
                sourceMode = nextMode,
                presets = activeList,
                rdsText = if (available) "Hardware Topway pronto • FM/AM sem app externo" else cur.rdsText
            )
        }
    }

    override fun onStatusFlags(flags: TunerStatusFlags) {
        _state.update {
            it.copy(
                isStereo = flags.stereoLocked || flags.stereoIndicator,
                isScanning = flags.scanning,
                isLocMode = flags.locMode
            )
        }
    }

    override fun onBandChanged(band: RadioBand) {
        _state.update { cur ->
            val bank = cur.bankPresets[band].orEmpty()
            cur.copy(
                band = band,
                presets = if (cur.sourceMode == RadioSourceMode.HARDWARE_FM_AM) bank else cur.presets
            )
        }
    }

    override fun onFrequencyChanged(bandHintIsAm: Boolean, value: Float, psName: String?) {
        // While the user is dragging/tapping, the tuner echoes stale frequencies; ignore those so
        // the dial doesn't jump back.
        val target = echoTarget
        if (SystemClock.elapsedRealtime() < echoUntilMs && target != null && abs(target - value) > 0.06f) {
            return
        }
        if (!psName.isNullOrBlank()) observeRds(bandHintIsAm, value, psName.trim())
        _state.update { cur ->
            val band = if (bandHintIsAm) RadioBand.AM else if (cur.band == RadioBand.AM) RadioBand.FM1 else cur.band
            val bank = cur.bankPresets[band].orEmpty()
            val match = findMatchingPreset(bank, value, band.isAm)
            val matchIdx = if (match != null) bank.indexOf(match) else -1
            val ps = psName ?: cur.rdsPsName
            cur.copy(
                band = band,
                currentFrequencyMhz = if (band.isAm) cur.currentFrequencyMhz else value,
                currentAmKhz = if (band.isAm) value.roundToInt() else cur.currentAmKhz,
                activePresetIndex = matchIdx,
                rdsPsName = ps,
                presets = if (cur.sourceMode == RadioSourceMode.HARDWARE_FM_AM) bank else cur.presets,
                currentStationName = resolveStationLabel(band, value, ps, match)
            )
        }
    }

    override fun onSignalOrPty(value: Int) {
        val level = (value and 0x0f).coerceIn(1, 5)
        _state.update { it.copy(signalLevel = level) }
    }

    override fun onPresetIndexChanged(slotIndex: Int) {
        _state.update { it.copy(activePresetIndex = slotIndex) }
    }

    override fun onPresetSlotReported(slotIndex: Int, rawFreq: Int, label: String?) {
        // Centralis owns the preset banks; the tuner's own memory is ignored on purpose.
        if (!ACCEPT_TUNER_PRESET_MEMORY) return
        _state.update { cur ->
            val isAm = rawFreq in 500..2000
            val band = when {
                isAm -> RadioBand.AM
                slotIndex >= 6 -> RadioBand.FM2
                else -> RadioBand.FM1
            }
            val bankIdx = if (!isAm && slotIndex in 6..11) slotIndex - 6 else slotIndex
            val list = cur.bankPresets[band].orEmpty().toMutableList()
            if (bankIdx !in list.indices) return@update cur
            val freqVal = if (isAm) rawFreq.toFloat() else TopwayRadioProtocol.twRawToMhz(rawFreq)
            val knownName = label ?: if (!isAm) stationNameFor(false, freqVal) else null
            val existing = list[bankIdx]
            val finalName = knownName
                ?: existing.name.takeIf { it.isNotBlank() && abs(existing.frequencyMhz - freqVal) < 0.08f }
                ?: TopwayRadioProtocol.formatFrequency(band, freqVal)
            list[bankIdx] = existing.copy(frequencyMhz = freqVal, name = finalName)
            persistBandPresets(band, list)
            val updatedBanks = cur.bankPresets.toMutableMap().apply { put(band, list) }
            cur.copy(
                bankPresets = updatedBanks,
                presets = if (cur.sourceMode == RadioSourceMode.HARDWARE_FM_AM && cur.band == band) list else cur.presets
            )
        }
    }

    override fun onRdsUpdate(af: Boolean?, ta: Boolean?, reg: Boolean?, radioText: String?) {
        _state.update { cur ->
            val nextRt = radioText ?: cur.rdsRadioText
            cur.copy(
                rdsAfEnabled = af ?: cur.rdsAfEnabled,
                rdsTaEnabled = ta ?: cur.rdsTaEnabled,
                rdsRadioText = nextRt,
                rdsText = nextRt.ifBlank { cur.rdsText }
            )
        }
    }

    private fun playStream(url: String) {
        if (bridge.isHardwareConnected) {
            bridge.deactivateAudio()
        }
        val player = exoPlayer ?: ExoPlayer.Builder(context)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                true
            )
            .build()
            .also { created ->
                created.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        _state.update { it.copy(isPlaying = isPlaying, isBuffering = false) }
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        _state.update {
                            it.copy(isBuffering = playbackState == Player.STATE_BUFFERING)
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        _state.update {
                            it.copy(
                                isPlaying = false,
                                isBuffering = false,
                                rdsText = "Sem conexão p/ Web Rádio • Use FM1/FM2/AM do carro"
                            )
                        }
                    }
                })
                exoPlayer = created
            }

        _state.update { it.copy(isBuffering = true, isMuted = false) }
        player.setMediaItem(MediaItem.fromUri(url))
        player.prepare()
        player.play()
    }

    private fun pauseWebPlayerOnly() {
        runCatching {
            if (exoPlayer?.isPlaying == true) {
                exoPlayer?.pause()
            }
        }
    }

    private fun requestAudioFocusForHardware() {
        releaseAux()                             // the radio takes the speakers back from the AUX input
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            @Suppress("DEPRECATION")
            am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
    }

    private fun findMatchingPreset(list: List<RadioStation>, value: Float, isAm: Boolean): RadioStation? {
        val tol = if (isAm) 2.5f else 0.08f
        return list.firstOrNull { abs(it.frequencyMhz - value) < tol }
    }

    // ------------------------------------------------------------ naming, throttling, echo

    private val learnedNames = HashMap<String, String>().apply {
        prefs.all.forEach { (k, v) -> if (k.startsWith("rds_") && v is String) put(k.removePrefix("rds_"), v) }
    }

    private fun stationKey(isAm: Boolean, freq: Float) =
        if (isAm) "am_${freq.roundToInt()}" else "fm_${(freq * 10).roundToInt()}"

    /** Directory name first, then a name learned from stable RDS, else null. */
    fun stationNameFor(isAm: Boolean, freq: Float): String? =
        RadioDirectory.nameFor(isAm, freq) ?: learnedNames[stationKey(isAm, freq)]

    private var rdsCandidate: String = ""
    private var rdsCandidateKey: String = ""
    private var rdsCandidateSince = 0L
    private var rdsCandidateHits = 0

    /**
     * Many stations scroll song titles through the PS field, so a PS only becomes a station name
     * after it stays identical for a while; directory stations are never renamed.
     */
    private fun observeRds(isAm: Boolean, freq: Float, ps: String) {
        val key = stationKey(isAm, freq)
        if (RadioDirectory.find(isAm, freq) != null || learnedNames.containsKey(key)) return
        if (ps.length < 2 || ps.all { it.isDigit() || it == '.' || it == ' ' }) return
        val now = SystemClock.elapsedRealtime()
        if (ps != rdsCandidate || key != rdsCandidateKey) {
            rdsCandidate = ps; rdsCandidateKey = key; rdsCandidateSince = now; rdsCandidateHits = 1
            return
        }
        rdsCandidateHits++
        if (rdsCandidateHits >= 4 && now - rdsCandidateSince > 8_000) {
            learnedNames[key] = ps
            prefs.edit().putString("rds_$key", ps).apply()
        }
    }

    @Volatile private var echoTarget: Float? = null
    @Volatile private var echoUntilMs = 0L

    private fun markEchoWindow(freq: Float) {
        echoTarget = freq
        echoUntilMs = SystemClock.elapsedRealtime() + 900
    }

    @Volatile private var hwAudioActive = false

    /** Audio routing + focus only when switching to the tuner, not on every frequency step. */
    private fun ensureHardwareAudio() {
        pauseWebPlayerOnly()
        if (hwAudioActive) return
        requestAudioFocusForHardware()
        bridge.activateAudio()
        hwAudioActive = true
    }

    private val tuneLock = Any()
    @Volatile private var lastTuneSentMs = 0L
    private var pendingTune: Pair<RadioBand, Float>? = null
    private var tuneFlushScheduled = false

    /** Latest-wins tuner writes, at most one per TUNE_INTERVAL_MS, off the main thread. */
    private fun sendTuneThrottled(band: RadioBand, freq: Float) {
        synchronized(tuneLock) {
            pendingTune = band to freq
            if (tuneFlushScheduled) return
            tuneFlushScheduled = true
        }
        scope.launch {
            val wait = TUNE_INTERVAL_MS - (SystemClock.elapsedRealtime() - lastTuneSentMs)
            if (wait > 0) delay(wait)
            val next = synchronized(tuneLock) {
                tuneFlushScheduled = false
                pendingTune.also { pendingTune = null }
            } ?: return@launch
            lastTuneSentMs = SystemClock.elapsedRealtime()
            runCatching { bridge.tuneDirect(next.first, next.second) }
        }
    }

    /**
     * Live dial drag: state (needle + name) moves instantly, the tuner follows throttled.
     * [commit] on finger-up keeps stale tuner echoes from pulling the dial back.
     */
    fun previewTune(freqValue: Float, commit: Boolean) {
        tuneFrequency(freqValue)
        if (commit) markEchoWindow(freqValue)
    }

    /** Tunes straight to a directory station (station buttons). */
    fun tuneToStation(station: DirectoryStation) {
        if (station.isAm != _state.value.band.isAm && _state.value.sourceMode == RadioSourceMode.HARDWARE_FM_AM) {
            selectBand(if (station.isAm) RadioBand.AM else RadioBand.FM1)
        }
        if (_state.value.sourceMode != RadioSourceMode.HARDWARE_FM_AM) {
            switchSourceMode(RadioSourceMode.HARDWARE_FM_AM)
        }
        tuneFrequency(station.frequency)
    }

    private fun resolveStationLabel(
        band: RadioBand,
        value: Float,
        psName: String,
        matchedPreset: RadioStation?
    ): String {
        stationNameFor(band.isAm, value)?.let { return it }
        if (matchedPreset != null && matchedPreset.name.isNotBlank() && !matchedPreset.name.first().isDigit()) return matchedPreset.name
        if (psName.isNotBlank()) return psName
        return TopwayRadioProtocol.formatFrequency(band, value)
    }

    private fun buildStatusSubtitle(st: RadioState): String {
        return when {
            !st.hardwareAvailable -> "Web Rádio • Toque em um preset"
            st.rdsRadioText.isNotBlank() -> st.rdsRadioText
            st.isScanning -> "Buscando emissoras..."
            else -> "${st.band.label} • Topway Hardware ${if (st.isStereo) "Stereo" else "Mono"}"
        }
    }

    fun release() {
        runCatching { exoPlayer?.release() }
        exoPlayer = null
        bridge.shutdown()
        _state.update { it.copy(isPlaying = false, isBuffering = false) }
    }

    private fun loadBandPresets(band: RadioBand, fallback: List<RadioStation>): List<RadioStation> {
        val raw = prefs.getString("bank_${band.name}_json", null) ?: return fallback
        return parseStationsJson(raw, fallback)
    }

    private fun loadWebPresets(): List<RadioStation> {
        val raw = prefs.getString("presets_json", null) ?: return defaultWebPresets()
        return parseStationsJson(raw, defaultWebPresets())
    }

    private fun parseStationsJson(raw: String, fallback: List<RadioStation>): List<RadioStation> {
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        RadioStation(
                            id = o.getString("id"),
                            frequencyMhz = o.getDouble("freq").toFloat(),
                            name = o.getString("name"),
                            genre = o.optString("genre", "FM"),
                            streamUrl = o.optString("url", "")
                        )
                    )
                }
            }.ifEmpty { fallback }
        }.getOrElse { fallback }
    }

    private fun persistBandPresets(band: RadioBand, list: List<RadioStation>) {
        prefs.edit().putString("bank_${band.name}_json", serializeStationsJson(list)).apply()
    }

    private fun persistWebPresets(list: List<RadioStation>) {
        prefs.edit().putString("presets_json", serializeStationsJson(list)).apply()
    }

    private fun serializeStationsJson(list: List<RadioStation>): String {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("freq", s.frequencyMhz.toDouble())
                    put("name", s.name)
                    put("genre", s.genre)
                    put("url", s.streamUrl)
                }
            )
        }
        return arr.toString()
    }
}
