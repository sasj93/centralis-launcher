package com.centralis.launcher.core.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.centralis.launcher.core.prefs.CentralisPreferences
import com.centralis.launcher.core.telemetry.TelemetryEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/** Software (Android audiofx) band, only used by the opt-in fallback when there is no MCU. */
data class EqBand(
    val index: Int,
    val centerFreqHz: Int,
    val levelMb: Int
)

enum class AudioBackend { DETECTING, HARDWARE, SOFTWARE, NONE }

data class HwBandUi(
    val sub: Int,
    val freqHz: Int,
    val db: Int,
    val minDb: Int,
    val maxDb: Int,
    val freqSelectSub: Int?,
    val freqOptionsHz: List<Int>,
    val freqIndex: Int?
)

data class AudioDspState(
    val backend: AudioBackend = AudioBackend.DETECTING,
    val status: String = "Procurando processador de áudio…",
    val chip: AudioChipFamily = AudioChipFamily.UNKNOWN,
    val chipCode: Int? = null,
    val mcuVersion: String? = null,
    val bands: List<HwBandUi> = emptyList(),
    val loudnessLevels: List<Int> = emptyList(),
    val loudness: Int? = null,
    val fader: Int? = null,
    val faderRange: SubRange? = null,
    val balance: Int? = null,
    val balanceRange: SubRange? = null,
    val subwoofer: Int? = null,
    val subwooferRange: SubRange? = null,
    val presets: List<AudioPreset> = AudioPresets.ALL,
    val selectedPresetId: String? = null,
    val hwVolume: Int? = null,
    val hwVolumeMax: Int = 30,
    val hwMuted: Boolean = false,
    val streamVolume: Int = 8,
    val maxStreamVolume: Int = 15,
    val scvEnabled: Boolean = false,
    val scvSensitivity: Int = 2,
    val scvActiveBoostSteps: Int = 0,
    val inCall: Boolean = false,
    val softwareFallbackEnabled: Boolean = false,
    val softwareBands: List<EqBand> = emptyList(),
    val softwareMinMb: Int = -1500,
    val softwareMaxMb: Int = 1500
)

/**
 * Audio control for the Topway T100. Tone (EQ / loudness / fader / balance / sub) runs in the
 * hardware audio processor through the MCU ([HardwareAudioBridge]), so it also affects FM/AM, which
 * never passes through Android. The old global Equalizer/BassBoost on session 0 is gone; it only
 * exists as an opt-in fallback when there is no MCU (emulator / other device).
 *
 * Volume: the real master volume is the MCU's (what 0x0203, 0..30). TWService pins STREAM_MUSIC at a
 * fixed level, and PhoneWindowManager forwards the volume keys to the MCU. [setStreamVolume] /
 * [refreshVolume] keep their Android meaning for existing callers; [setHardwareVolume] and the
 * speed-sensitive volume use the MCU path.
 */
@Singleton
class AudioDspEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferences: CentralisPreferences,
    private val telemetryEngine: TelemetryEngine
) {
    private val tag = HardwareAudioBridge.TAG
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val store = context.getSharedPreferences("centralis_hw_audio", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(
        AudioDspState(
            softwareFallbackEnabled = store.getBoolean(KEY_SW_FALLBACK, false),
            selectedPresetId = store.getString(KEY_PRESET, null)
        )
    )
    val state: StateFlow<AudioDspState> = _state.asStateFlow()

    private val bridge = HardwareAudioBridge(object : HardwareAudioBridge.Listener {
        override fun onAvailability(available: Boolean, status: String) { scope.launch { onBridgeAvailability(available, status) } }
        override fun onChipDetected(code: Int?, family: AudioChipFamily, version: String) { scope.launch { onChip(code, family, version) } }
        override fun onEqSnapshot(snapshot: McuAudioSnapshot) { scope.launch { onSnapshot(snapshot) } }
        override fun onVolume(volume: McuVolume) { scope.launch { onHwVolume(volume) } }
        override fun onCallState(inCall: Boolean) { scope.launch { bridgeInCall = inCall; refreshCallFlag() } }
    })

    // Hardware state (main thread only).
    private var profile: ChipProfile? = null
    private var reported: McuAudioSnapshot? = null
    private val current = HashMap<Int, Int>()
    private val lastLocalWriteMs = HashMap<Int, Long>()
    private var desired: MutableMap<Int, Int> = HardwareAudioSync.deserialize(store.getString(KEY_VALUES, null)).toMutableMap()
    private var reapplyPending = true

    // Speed-sensitive volume.
    private var scvEnabled = false
    private var scvSensitivity = 2
    private var scvBoost = 0
    private var scvLastStepMs = 0L
    private var hwBase: Int? = null
    private var hwMax = 30
    private var hwMuted = false
    private var expectedEchoLevel: Int? = null
    private var bridgeInCall = false
    private var androidBaseVolume = 8

    // Software fallback (opt-in, no MCU only).
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null

    init {
        refreshVolume()
        observeSettings()
        registerIgnition()
        scope.launch {
            val ok = withContext(Dispatchers.IO) { bridge.connect() }
            if (!ok) enableSoftwareFallbackIfWanted()
        }
        scope.launch { scvLoop() }
    }

    // ------------------------------------------------------------------ bridge events

    private fun onBridgeAvailability(available: Boolean, status: String) {
        _state.update {
            it.copy(
                backend = if (available) AudioBackend.DETECTING else if (equalizer != null) AudioBackend.SOFTWARE else AudioBackend.NONE,
                status = if (available) "MCU conectado, identificando chip…" else "Sem processador de hardware: $status"
            )
        }
    }

    private fun onChip(code: Int?, family: AudioChipFamily, version: String) {
        profile = ChipProfile.forFamily(family)
        val storedChip = store.getInt(KEY_CHIP, -1)
        val chipMismatch = desired.isNotEmpty() && storedChip != -1 && storedChip != (code ?: -1)
        _state.update {
            it.copy(
                backend = if (profile != null) AudioBackend.HARDWARE else AudioBackend.NONE,
                chip = family,
                chipCode = code,
                mcuVersion = version,
                status = if (profile != null) "Hardware: ${family.label}" else "Chip ${family.label}: sem controle (só leitura)"
            )
        }
        if (chipMismatch) {
            Log.w(tag, "ajustes salvos são do chip $storedChip, central reporta $code: não reaplico")
            desired.clear()
            persist()
        }
        bridge.query()
        publishHardware()
    }

    private fun onSnapshot(snap: McuAudioSnapshot) {
        reported = snap
        val now = SystemClock.elapsedRealtime()
        snap.toMap().forEach { (sub, v) ->
            // Do not let a stale echo yank a slider the user is still dragging.
            if (now - (lastLocalWriteMs[sub] ?: 0L) > 800L) current[sub] = v
        }
        val p = profile
        if (p != null && reapplyPending) {
            reapplyPending = false
            val writes = HardwareAudioSync.pendingWrites(p, desired, snap)
            if (writes.isEmpty()) {
                Log.i(tag, "MCU já está com os ajustes salvos (${desired.size} valores): nada a reaplicar")
            } else {
                Log.i(tag, "reaplicando ${writes.size} valores diferentes do MCU: $writes")
                writes.forEach { (s, v) -> current[s] = v; lastLocalWriteMs[s] = now }
                bridge.writeBatch(writes)
                scope.launch { delay(600); bridge.query() }
            }
        }
        publishHardware()
    }

    private fun onHwVolume(v: McuVolume) {
        hwMax = v.max
        hwMuted = v.muted
        val echo = expectedEchoLevel
        if (echo != null && v.level == echo) {
            expectedEchoLevel = null
        } else {
            // A real user change (knob, wheel, factory overlay): new base under the active boost.
            hwBase = (v.level - scvBoost).coerceAtLeast(0)
            expectedEchoLevel = null
        }
        _state.update { it.copy(hwVolume = v.level, hwVolumeMax = v.max, hwMuted = v.muted) }
    }

    private fun publishHardware() {
        val p = profile ?: return
        val bands = p.bands.map { b ->
            val raw = current[b.sub] ?: b.flatRaw
            val idx = b.freqSelectSub?.let { current[it] }?.takeIf { it in b.freqOptionsHz.indices }
            HwBandUi(
                sub = b.sub,
                freqHz = idx?.let { b.freqOptionsHz[it] } ?: b.freqHz,
                db = b.rawToDb(raw),
                minDb = b.minDb,
                maxDb = b.maxDb,
                freqSelectSub = b.freqSelectSub,
                freqOptionsHz = b.freqOptionsHz,
                freqIndex = idx
            )
        }
        _state.update {
            it.copy(
                bands = bands,
                loudnessLevels = p.loudnessLevels,
                loudness = p.loudnessSub?.let { s -> current[s] },
                fader = p.fader?.let { r -> current[r.sub] ?: r.default },
                faderRange = p.fader,
                balance = p.balance?.let { r -> current[r.sub] ?: r.default },
                balanceRange = p.balance,
                subwoofer = p.subwoofer?.let { r -> current[r.sub] ?: r.default },
                subwooferRange = p.subwoofer
            )
        }
    }

    // ------------------------------------------------------------------ hardware controls (UI API)

    private fun userWrite(sub: Int, value: Int, keepPreset: Boolean = false): Boolean {
        val p = profile ?: return false
        val enc = p.encodeWrite(sub, value) ?: return false
        if (!bridge.writeAudio(enc.first, enc.second)) return false
        current[enc.first] = enc.second
        lastLocalWriteMs[enc.first] = SystemClock.elapsedRealtime()
        desired[enc.first] = enc.second
        if (!keepPreset) store.edit().putString(KEY_PRESET, null).apply()
        persist()
        if (!keepPreset) _state.update { it.copy(selectedPresetId = null) }
        publishHardware()
        return true
    }

    /** Sets a band gain in factory-scale dB. Forces the chip into its custom mode first. */
    fun setBandDb(sub: Int, db: Int) {
        val p = profile ?: return
        val band = p.bands.firstOrNull { it.sub == sub } ?: return
        ensureCustomMode(p)
        userWrite(sub, band.dbToRaw(db))
    }

    /** ASP3702 only: picks one of the 4 centre frequencies of a band. */
    fun setBandFrequencyIndex(sub: Int, index: Int) {
        val p = profile ?: return
        val band = p.bands.firstOrNull { it.sub == sub } ?: return
        val sel = band.freqSelectSub ?: return
        ensureCustomMode(p)
        userWrite(sel, index.coerceIn(0, band.freqOptionsHz.size - 1))
    }

    fun setLoudness(level: Int) { profile?.loudnessSub?.let { userWrite(it, level) } }
    fun setFader(value: Int) { profile?.fader?.let { userWrite(it.sub, value, keepPreset = true) } }
    fun setBalance(value: Int) { profile?.balance?.let { userWrite(it.sub, value, keepPreset = true) } }
    fun setSubwoofer(value: Int) { profile?.subwoofer?.let { userWrite(it.sub, value) } }

    fun centerFaderBalance() {
        val p = profile ?: return
        p.fader?.let { userWrite(it.sub, it.default, keepPreset = true) }
        p.balance?.let { userWrite(it.sub, it.default, keepPreset = true) }
    }

    private fun ensureCustomMode(p: ChipProfile) {
        val m = p.mode ?: return
        val custom = p.customModeValue ?: return
        if (current[m.sub] != custom) userWrite(m.sub, custom, keepPreset = true)
    }

    /** Re-reads everything from the MCU (and re-detects the chip). */
    fun refreshHardware() {
        if (!bridge.connected) return
        bridge.queryChip()
        bridge.query()
        bridge.queryVolume()
    }

    fun applyPreset(presetIndex: Int) {
        AudioPresets.ALL.getOrNull(presetIndex)?.let { applyPreset(it) }
    }

    fun applyPreset(preset: AudioPreset) {
        val p = profile
        if (p != null) {
            val targets = AudioPresets.targetsFor(p, preset)
            val writes = targets.mapNotNull { (s, v) -> p.encodeWrite(s, v) }
                .sortedWith(compareBy({ p.writeOrder(it.first) }, { it.first }))
            val now = SystemClock.elapsedRealtime()
            writes.forEach { (s, v) -> current[s] = v; lastLocalWriteMs[s] = now; desired[s] = v }
            Log.i(tag, "preset '${preset.id}' -> $writes")
            bridge.writeBatch(writes)
            scope.launch { delay(600); bridge.query() }
            persist()
            publishHardware()
        } else if (equalizer != null) {
            applySoftwarePreset(preset)
        }
        store.edit().putString(KEY_PRESET, preset.id).apply()
        _state.update { it.copy(selectedPresetId = preset.id) }
        scope.launch { preferences.setDspPresetIndex(AudioPresets.ALL.indexOf(preset).coerceAtLeast(0)) }
    }

    private fun persist() {
        store.edit()
            .putString(KEY_VALUES, HardwareAudioSync.serialize(desired))
            .putInt(KEY_CHIP, _state.value.chipCode ?: -1)
            .apply()
    }

    // ------------------------------------------------------------------ volume

    /** Android STREAM_MUSIC (kept for voice ducking / existing callers). */
    fun refreshVolume() {
        val am = audioManager ?: return
        val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (profile == null) androidBaseVolume = (cur - scvBoost).coerceAtLeast(0)
        _state.update { it.copy(streamVolume = cur, maxStreamVolume = max) }
        if (bridge.connected) bridge.queryVolume()
    }

    fun setStreamVolume(volume: Int) {
        val am = audioManager ?: return
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val clamped = volume.coerceIn(0, max)
        if (!bridge.connected) androidBaseVolume = (clamped - scvBoost).coerceAtLeast(0)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, clamped, 0)
        _state.update { it.copy(streamVolume = clamped, maxStreamVolume = max) }
    }

    /** Master (MCU) volume 0..[AudioDspState.hwVolumeMax]; the user's choice becomes the SCV base. */
    fun setHardwareVolume(level: Int) {
        if (!bridge.connected) return
        val v = level.coerceIn(0, hwMax)
        hwBase = (v - scvBoost).coerceAtLeast(0)
        expectedEchoLevel = v
        bridge.setVolume(v, hwMax)
        _state.update { it.copy(hwVolume = v) }
    }

    private fun observeSettings() {
        scope.launch {
            preferences.settingsFlow.collect { s ->
                scvEnabled = s.scvEnabled
                scvSensitivity = s.scvSensitivity
                _state.update { it.copy(scvEnabled = s.scvEnabled, scvSensitivity = s.scvSensitivity) }
            }
        }
    }

    private fun refreshCallFlag(): Boolean {
        val mode = audioManager?.mode ?: AudioManager.MODE_NORMAL
        val inCall = bridgeInCall || mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION
        if (inCall != _state.value.inCall) _state.update { it.copy(inCall = inCall) }
        return inCall
    }

    /**
     * Speed-sensitive volume, one evaluation per second, at most one step every 2.5 s.
     * During a call (or mute) the boost is withdrawn and frozen at 0.
     */
    private suspend fun scvLoop() {
        while (true) {
            delay(1000)
            runCatching { scvTick() }.onFailure { Log.w(tag, "SCV: ${it.message}") }
        }
    }

    private fun scvTick() {
        val inCall = refreshCallFlag()
        val speed = telemetryEngine.liveSpeedKmh.value
        val hardware = bridge.connected && _state.value.hwVolume != null
        val target = if (!scvEnabled || inCall || (hardware && hwMuted)) 0
        else SpeedVolumeMath.targetBoost(speed, scvSensitivity, scvBoost)
        if (target == scvBoost) return
        val now = SystemClock.elapsedRealtime()
        val urgent = target < scvBoost && (inCall || !scvEnabled)
        if (!urgent && now - scvLastStepMs < 2500L) return
        val next = if (urgent) target else SpeedVolumeMath.stepToward(scvBoost, target)
        scvLastStepMs = now
        if (hardware) {
            val base = hwBase ?: return
            val level = SpeedVolumeMath.level(base, next, hwMax)
            scvBoost = next
            expectedEchoLevel = level
            Log.i(tag, "SCV ${speed.roundToInt()} km/h: base $base + $next -> $level/$hwMax")
            bridge.setVolume(level, hwMax)
            _state.update { it.copy(scvActiveBoostSteps = next, hwVolume = level) }
        } else {
            val am = audioManager ?: return
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val level = SpeedVolumeMath.level(androidBaseVolume, next, max)
            scvBoost = next
            am.setStreamVolume(AudioManager.STREAM_MUSIC, level, 0)
            _state.update { it.copy(scvActiveBoostSteps = next, streamVolume = level) }
        }
    }

    // ------------------------------------------------------------------ ignition

    private fun registerIgnition() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.action == ACC_OFF) {
                    scope.launch {
                        // Do not let the MCU save a speed-boosted level as the next start-up volume.
                        val base = hwBase
                        if (bridge.connected && scvBoost > 0 && base != null) {
                            Log.i(tag, "ACC_OFF: devolvendo volume à base $base (tirando +$scvBoost)")
                            scvBoost = 0
                            expectedEchoLevel = base
                            bridge.setVolume(base, hwMax)
                            _state.update { it.copy(scvActiveBoostSteps = 0, hwVolume = base) }
                        }
                    }
                    return
                }
                if (i.action != ACC_ON) return
                scope.launch {
                    Log.i(tag, "ACC_ON: vou conferir os ajustes de áudio no MCU")
                    reapplyPending = true
                    // The level the MCU restores is the one we left; keep it as an echo, not a user change.
                    expectedEchoLevel = _state.value.hwVolume
                    delay(3000)
                    if (bridge.connected) {
                        bridge.queryChip()
                        bridge.query()
                        bridge.queryVolume()
                    }
                }
            }
        }
        val f = IntentFilter(ACC_ON).apply { addAction(ACC_OFF) }
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, f, Context.RECEIVER_EXPORTED)
            else context.registerReceiver(receiver, f)
        }
    }

    // ------------------------------------------------------------------ software fallback (opt-in)

    fun setSoftwareFallbackEnabled(enabled: Boolean) {
        store.edit().putBoolean(KEY_SW_FALLBACK, enabled).apply()
        _state.update { it.copy(softwareFallbackEnabled = enabled) }
        if (bridge.connected) return
        if (enabled) enableSoftwareFallbackIfWanted() else releaseSoftware()
    }

    private fun enableSoftwareFallbackIfWanted() {
        if (!store.getBoolean(KEY_SW_FALLBACK, false) || bridge.connected || equalizer != null) {
            if (!bridge.connected && equalizer == null) _state.update { it.copy(backend = AudioBackend.NONE) }
            return
        }
        val eq = runCatching { Equalizer(0, 0).apply { enabled = true } }.getOrNull()
        bassBoost = runCatching { BassBoost(0, 0).apply { enabled = false } }.getOrNull()
        equalizer = eq
        if (eq == null) {
            _state.update { it.copy(backend = AudioBackend.NONE, status = "Sem processador de hardware e sem Equalizer") }
            return
        }
        val range = eq.bandLevelRange
        val bands = (0 until eq.numberOfBands.toInt().coerceIn(1, 5)).map { i ->
            EqBand(i, eq.getCenterFreq(i.toShort()) / 1000, eq.getBandLevel(i.toShort()).toInt())
        }
        Log.i(tag, "fallback por software ativo (${bands.size} bandas, sessão 0)")
        _state.update {
            it.copy(
                backend = AudioBackend.SOFTWARE,
                status = "Modo software (sem MCU): pode distorcer e não afeta o rádio",
                softwareBands = bands,
                softwareMinMb = range[0].toInt(),
                softwareMaxMb = range[1].toInt()
            )
        }
    }

    fun setSoftwareBandLevel(bandIndex: Int, levelMb: Int) {
        val eq = equalizer ?: return
        val s = _state.value
        val clamped = levelMb.coerceIn(s.softwareMinMb, s.softwareMaxMb)
        runCatching { eq.setBandLevel(bandIndex.toShort(), clamped.toShort()) }
        _state.update { cur ->
            cur.copy(
                softwareBands = cur.softwareBands.map { if (it.index == bandIndex) it.copy(levelMb = clamped) else it },
                selectedPresetId = null
            )
        }
    }

    private fun applySoftwarePreset(preset: AudioPreset) {
        val eq = equalizer ?: return
        val s = _state.value
        val bands = s.softwareBands.map { b ->
            // Factory dB scale is gentle; 1 step ~ 1.5 dB here, kept negative-biased to avoid clipping.
            val mb = ((preset.dbAt(b.centerFreqHz) * 150f) - 150f).roundToInt().coerceIn(s.softwareMinMb, s.softwareMaxMb)
            runCatching { eq.setBandLevel(b.index.toShort(), mb.toShort()) }
            b.copy(levelMb = mb)
        }
        _state.update { it.copy(softwareBands = bands) }
    }

    private fun releaseSoftware() {
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        equalizer = null
        bassBoost = null
        if (!bridge.connected) _state.update { it.copy(backend = AudioBackend.NONE, softwareBands = emptyList()) }
    }

    fun release() {
        releaseSoftware()
    }

    private companion object {
        const val ACC_ON = "com.unisound.intent.action.ACC_ON"
        const val ACC_OFF = "com.unisound.intent.action.ACC_OFF"
        const val KEY_VALUES = "desired_values"
        const val KEY_CHIP = "desired_chip"
        const val KEY_PRESET = "preset_id"
        const val KEY_SW_FALLBACK = "software_fallback"
    }
}
