package com.centralis.launcher.core.audio

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * Pure (Android-free) model of the Topway T100 MCU audio protocol, reverse engineered from the
 * factory `com.tw.eq` app.
 *
 * Everything that is sent to the MCU goes through [ChipProfile.encodeWrite], which only accepts
 * subcommands mapped for the detected chip and clamps the value to the range the factory UI uses.
 */
object McuAudioCodes {
    /** 0x0101: audio processor (EQ). write(257, sub, value); event obj = ByteArray indexed by sub. */
    const val EQ = 257
    /** 0x010A: MCU version. write(266, 255) -> event arg1 = 0, obj = "xxx-xxx-xxx-NNNc..." */
    const val MCU_INFO = 266
    /** 0x0203: hardware (MCU) master volume. write(515,1,level) / write(515,0,mute) / write(515,255). */
    const val VOLUME = 515
    /** 0x0302: phone call state from the MCU/BT (arg1 != 0 = in call). Read only. */
    const val CALL_STATE = 770
    /** Generic "send me the current state" argument. */
    const val QUERY = 255

    val OPEN_IDS: ShortArray = shortArrayOf(EQ.toShort(), MCU_INFO.toShort(), VOLUME.toShort(), CALL_STATE.toShort())
}

enum class AudioChipFamily(val label: String, val supported: Boolean) {
    PT2313("PT2313 (analógico, 12 pontos)", true),
    ASP3702("ASP3702 / Normal (3 bandas paramétricas)", true),
    ROHM("ROHM DSP (balanço/sub apenas)", true),
    AK7602("AK7602 (não mapeado)", false),
    AK7604("AK7604 (não mapeado)", false),
    SI47925("SI47925 (não mapeado)", false),
    UNKNOWN("Desconhecido", false);

    companion object {
        /** Same routing as EQActivity.Dc(): 3 PT2313, 6 ROHM, 7 AK7602, 8 AK7604, 9 SI47925, else ASP3702. */
        fun fromCode(code: Int?): AudioChipFamily = when (code) {
            null -> UNKNOWN
            3 -> PT2313
            6 -> ROHM
            7 -> AK7602
            8 -> AK7604
            9 -> SI47925
            else -> ASP3702
        }
    }
}

/** Integer range of one MCU subcommand. */
data class SubRange(val sub: Int, val min: Int, val max: Int, val default: Int) {
    fun clamp(v: Int): Int = v.coerceIn(min, max)
}

/**
 * One EQ point. Raw value [minRaw]..[maxRaw], [flatRaw] = 0 dB on the factory UI scale
 * (the factory labels one raw step as "1 db").
 */
data class EqBandSpec(
    val sub: Int,
    val freqHz: Int,
    val minRaw: Int,
    val maxRaw: Int,
    val flatRaw: Int,
    /** Optional centre-frequency selector subcommand (ASP3702: 8..10, value = index into [freqOptionsHz]). */
    val freqSelectSub: Int? = null,
    val freqOptionsHz: List<Int> = emptyList()
) {
    val minDb: Int get() = minRaw - flatRaw
    val maxDb: Int get() = maxRaw - flatRaw
    fun dbToRaw(db: Int): Int = (db + flatRaw).coerceIn(minRaw, maxRaw)
    fun rawToDb(raw: Int): Int = raw.coerceIn(minRaw, maxRaw) - flatRaw
}

data class ChipProfile(
    val family: AudioChipFamily,
    val bands: List<EqBandSpec>,
    /** Preset/mode subcommand (0) and the value that means "user/custom" (bands editable). */
    val mode: SubRange?,
    val customModeValue: Int?,
    /** Loudness subcommand and the allowed values (first = off). */
    val loudnessSub: Int?,
    val loudnessLevels: List<Int>,
    /** Fader (front/rear, 0 = front) and balance (0 = left); centre = default. */
    val fader: SubRange?,
    val balance: SubRange?,
    val subwoofer: SubRange?
) {
    /** Every subcommand this profile is allowed to write, with its clamp range. */
    val writable: Map<Int, SubRange> = buildMap {
        mode?.let { put(it.sub, it) }
        bands.forEach { b ->
            put(b.sub, SubRange(b.sub, b.minRaw, b.maxRaw, b.flatRaw))
            b.freqSelectSub?.let { put(it, SubRange(it, 0, (b.freqOptionsHz.size - 1).coerceAtLeast(0), 0)) }
        }
        loudnessSub?.let { put(it, SubRange(it, loudnessLevels.min(), loudnessLevels.max(), loudnessLevels.first())) }
        fader?.let { put(it.sub, it) }
        balance?.let { put(it.sub, it) }
        subwoofer?.let { put(it.sub, it) }
    }

    /**
     * Returns the (sub, value) to send, or null if [sub] is not mapped for this chip (never send it).
     * Loudness snaps to the nearest allowed level.
     */
    fun encodeWrite(sub: Int, value: Int): Pair<Int, Int>? {
        if (sub == McuAudioCodes.QUERY) return null
        val range = writable[sub] ?: return null
        if (sub == loudnessSub) {
            val snapped = loudnessLevels.minByOrNull { abs(it - value) } ?: return null
            return sub to snapped
        }
        return sub to range.clamp(value)
    }

    /** Write order: mode first (so the chip is in custom mode), then frequency selectors, then the rest. */
    fun writeOrder(sub: Int): Int = when {
        sub == mode?.sub -> 0
        bands.any { it.freqSelectSub == sub } -> 1
        bands.any { it.sub == sub } -> 2
        else -> 3
    }

    companion object {
        private val PT2313_FREQS = listOf(60, 80, 100, 120, 500, 1000, 1500, 2000, 7500, 10000, 12000, 15000)

        /** com.tw.eq: fragment_eq_pt2313 (12 x EqScaleView 0..6, min -3 max 3), f.b.b.a (sub = type + 10). */
        val PT2313 = ChipProfile(
            family = AudioChipFamily.PT2313,
            bands = PT2313_FREQS.mapIndexed { i, f -> EqBandSpec(sub = 11 + i, freqHz = f, minRaw = 0, maxRaw = 6, flatRaw = 3) },
            mode = SubRange(0, 0, 8, 0),
            customModeValue = 0,
            loudnessSub = 5,
            loudnessLevels = listOf(0, 2),
            fader = SubRange(6, 0, 18, 9),
            balance = SubRange(7, 0, 18, 9),
            subwoofer = null
        )

        /** com.tw.eq: d.b.a.h/g (ASP3702 3 bands), d.a.g/fragment_zone_normal (sub 4/5), zone 6/7. */
        val ASP3702 = ChipProfile(
            family = AudioChipFamily.ASP3702,
            bands = listOf(
                EqBandSpec(1, 80, 0, 14, 7, freqSelectSub = 8, freqOptionsHz = listOf(60, 80, 100, 120)),
                EqBandSpec(2, 1000, 0, 14, 7, freqSelectSub = 9, freqOptionsHz = listOf(500, 1000, 1500, 2000)),
                EqBandSpec(3, 10000, 0, 14, 7, freqSelectSub = 10, freqOptionsHz = listOf(7500, 10000, 12000, 15000))
            ),
            mode = SubRange(0, 0, 16, 16),
            customModeValue = 16,
            loudnessSub = 5,
            loudnessLevels = listOf(0, 1, 2, 3),
            fader = SubRange(6, 0, 18, 9),
            balance = SubRange(7, 0, 18, 9),
            subwoofer = SubRange(4, 0, 14, 7)
        )

        /**
         * ROHM DSP: its EQ needs biquad coefficient blobs (g.d.a.d.a) and is NOT driven by us.
         * Only zone (42 = fader, 43 = balance) and subwoofer gain (34, default 7) are mapped.
         */
        val ROHM = ChipProfile(
            family = AudioChipFamily.ROHM,
            bands = emptyList(),
            mode = null,
            customModeValue = null,
            loudnessSub = null,
            loudnessLevels = emptyList(),
            fader = SubRange(42, 0, 18, 9),
            balance = SubRange(43, 0, 18, 9),
            subwoofer = SubRange(34, 0, 14, 7)
        )

        fun forFamily(family: AudioChipFamily): ChipProfile? = when (family) {
            AudioChipFamily.PT2313 -> PT2313
            AudioChipFamily.ASP3702 -> ASP3702
            AudioChipFamily.ROHM -> ROHM
            else -> null
        }
    }
}

/** Decoded what=257 event: obj is a ByteArray where index == subcommand. */
class McuAudioSnapshot(private val raw: IntArray) {
    val size: Int get() = raw.size
    operator fun get(sub: Int): Int? = raw.getOrNull(sub)
    fun toMap(): Map<Int, Int> = raw.withIndex().associate { it.index to it.value }

    companion object {
        fun fromBytes(bytes: ByteArray): McuAudioSnapshot = McuAudioSnapshot(IntArray(bytes.size) { bytes[it].toInt() and 0xFF })
    }
}

data class McuVolume(val level: Int, val max: Int, val muted: Boolean)

object McuAudioDecoder {
    /** EQService handler: Integer.parseInt(version.split("-")[3].substring(3, 4), 16). */
    fun chipCodeFromVersion(version: String?): Int? {
        val part = version?.split("-")?.getOrNull(3) ?: return null
        if (part.length < 4) return null
        return part.substring(3, 4).toIntOrNull(16)
    }

    /** what=515: arg1 = level | (mute << 31), arg2 = max (bit 31 masked). */
    fun decodeVolume(arg1: Int, arg2: Int): McuVolume {
        val level = arg1 and 0x7FFFFFFF
        val max = (arg2 and 0x7FFFFFFF).let { if (it in 1..100) it else 30 }
        return McuVolume(level.coerceIn(0, max), max, (arg1 and Int.MIN_VALUE) != 0)
    }
}

/** A preset is a target curve on the factory dB scale plus optional loudness / sub offsets. */
data class AudioPreset(
    val id: String,
    val label: String,
    /** (frequency Hz, dB) control points; interpolated on a log-frequency axis. */
    val curve: List<Pair<Int, Float>>,
    /** 0 = off, 1 = on (lowest non-zero level), 2 = max level. */
    val loudness: Int,
    /** Offset from the subwoofer default, in raw steps. */
    val subOffset: Int = 0
) {
    fun dbAt(freqHz: Int): Float {
        if (curve.isEmpty()) return 0f
        val sorted = curve.sortedBy { it.first }
        if (freqHz <= sorted.first().first) return sorted.first().second
        if (freqHz >= sorted.last().first) return sorted.last().second
        val x = ln(freqHz.toDouble())
        for (i in 0 until sorted.size - 1) {
            val (f0, d0) = sorted[i]
            val (f1, d1) = sorted[i + 1]
            if (freqHz in f0..f1) {
                val t = (x - ln(f0.toDouble())) / (ln(f1.toDouble()) - ln(f0.toDouble()))
                return (d0 + (d1 - d0) * t).toFloat()
            }
        }
        return 0f
    }
}

object AudioPresets {
    val FLAT = AudioPreset("flat", "Flat", listOf(60 to 0f, 15000 to 0f), loudness = 0)

    /** Honda Fit 2013 LX: 4 door speakers, thin low end, slight boxiness ~500 Hz. */
    val HONDA_FIT = AudioPreset(
        "fit", "Honda Fit — equilibrado",
        listOf(60 to 2f, 100 to 2f, 120 to 1f, 500 to -1f, 1000 to 0f, 2000 to 1f, 7500 to 1f, 15000 to 1f),
        loudness = 1
    )
    val VOCAL = AudioPreset(
        "vocal", "Vocal/Rádio",
        listOf(60 to -1f, 120 to -1f, 500 to 1f, 1000 to 2f, 2000 to 2f, 7500 to 1f, 15000 to 0f),
        loudness = 0
    )
    val BASS = AudioPreset(
        "bass", "Graves",
        listOf(60 to 3f, 100 to 3f, 120 to 2f, 500 to 0f, 2000 to 0f, 7500 to 1f, 15000 to 1f),
        loudness = 1, subOffset = 2
    )
    /** Road noise masks lows and the presence band: lift both, keep mids neutral. */
    val ROAD = AudioPreset(
        "road", "Estrada",
        listOf(60 to 2f, 120 to 2f, 500 to 0f, 1000 to 1f, 2000 to 2f, 7500 to 2f, 15000 to 1f),
        loudness = 2, subOffset = 1
    )

    val ALL: List<AudioPreset> = listOf(FLAT, HONDA_FIT, VOCAL, BASS, ROAD)

    fun byId(id: String?): AudioPreset? = ALL.firstOrNull { it.id == id }

    /**
     * Raw values for [preset] on [profile]. Fader/balance are not touched (they are not tone).
     * Map is keyed by subcommand and already clamped.
     */
    fun targetsFor(profile: ChipProfile, preset: AudioPreset): Map<Int, Int> = buildMap {
        if (profile.mode != null && profile.customModeValue != null) put(profile.mode.sub, profile.customModeValue)
        profile.bands.forEach { b ->
            val freq = b.freqHz
            put(b.sub, b.dbToRaw(preset.dbAt(freq).roundToInt()))
        }
        if (profile.loudnessSub != null && profile.loudnessLevels.isNotEmpty()) {
            val lv = profile.loudnessLevels
            val v = when (preset.loudness) {
                0 -> lv.first()
                1 -> lv.getOrElse(1) { lv.last() }
                else -> lv.last()
            }
            put(profile.loudnessSub, v)
        }
        profile.subwoofer?.let { put(it.sub, it.clamp(it.default + preset.subOffset)) }
    }
}

object HardwareAudioSync {
    /**
     * Writes needed to bring the MCU from [reported] to [desired]: only differing, writable, clamped
     * values, in safe order. Unknown subcommands in [desired] are dropped.
     */
    fun pendingWrites(profile: ChipProfile, desired: Map<Int, Int>, reported: McuAudioSnapshot?): List<Pair<Int, Int>> =
        desired.mapNotNull { (sub, v) -> profile.encodeWrite(sub, v) }
            .filter { (sub, v) -> reported?.get(sub) != v }
            .sortedWith(compareBy({ profile.writeOrder(it.first) }, { it.first }))

    /** "11:3,12:4" <-> map. Invalid entries are skipped. */
    fun serialize(values: Map<Int, Int>): String = values.entries.sortedBy { it.key }.joinToString(",") { "${it.key}:${it.value}" }

    fun deserialize(text: String?): Map<Int, Int> {
        if (text.isNullOrBlank()) return emptyMap()
        return text.split(",").mapNotNull { e ->
            val p = e.split(":")
            val k = p.getOrNull(0)?.trim()?.toIntOrNull()
            val v = p.getOrNull(1)?.trim()?.toIntOrNull()
            if (k != null && v != null && k in 0..254) k to v else null
        }.toMap()
    }
}

/**
 * Speed-sensitive volume: +1 hardware step per ~20 km/h above 40 km/h, max +4, with hysteresis.
 * [sensitivity] 1..3 changes the step width (30 / 20 / 15 km/h).
 */
object SpeedVolumeMath {
    const val START_KMH = 40f
    const val MAX_BOOST = 4
    private const val HYSTERESIS_KMH = 4f

    fun stepWidthKmh(sensitivity: Int): Float = when (sensitivity.coerceIn(1, 3)) {
        1 -> 30f
        3 -> 15f
        else -> 20f
    }

    fun rawBoost(speedKmh: Float, sensitivity: Int): Int {
        if (speedKmh <= START_KMH) return 0
        val steps = ((speedKmh - START_KMH) / stepWidthKmh(sensitivity)).toInt()
        return steps.coerceIn(0, MAX_BOOST)
    }

    /** Boost with hysteresis: only drop a step once the speed is [HYSTERESIS_KMH] below its threshold. */
    fun targetBoost(speedKmh: Float, sensitivity: Int, currentBoost: Int): Int {
        val up = rawBoost(speedKmh, sensitivity)
        if (up >= currentBoost) return up
        val down = rawBoost(speedKmh + HYSTERESIS_KMH, sensitivity)
        return down.coerceAtMost(currentBoost)
    }

    /** Moves [current] at most one step toward [target] (smooth ramp). */
    fun stepToward(current: Int, target: Int): Int = when {
        target > current -> current + 1
        target < current -> current - 1
        else -> current
    }

    /** Absolute ceiling for any automatic raise: 80% of the hardware max. */
    fun cap(max: Int): Int = (max * 0.8f).toInt().coerceAtLeast(1)

    /** Final level: base + boost, never above [cap] (unless the user himself is already above it). */
    fun level(base: Int, boost: Int, max: Int): Int {
        if (boost <= 0) return base.coerceIn(0, max)
        val c = cap(max)
        val target = base + boost
        return if (base >= c) base.coerceIn(0, max) else target.coerceAtMost(c).coerceIn(0, max)
    }
}
