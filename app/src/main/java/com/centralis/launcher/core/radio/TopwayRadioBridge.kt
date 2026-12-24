package com.centralis.launcher.core.radio

import android.os.Handler
import android.os.HandlerThread
import android.os.Message
import android.util.Log
import java.lang.reflect.Method
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class RadioBand(
    val twCode: Int,
    val label: String,
    val isAm: Boolean,
    val minVal: Float,
    val maxVal: Float,
    val stepVal: Float
) {
    FM1(twCode = 0, label = "FM1", isAm = false, minVal = 87.5f, maxVal = 108.0f, stepVal = 0.2f),
    FM2(twCode = 1, label = "FM2", isAm = false, minVal = 87.5f, maxVal = 108.0f, stepVal = 0.2f),
    AM(twCode = 2, label = "AM", isAm = true, minVal = 530f, maxVal = 1710f, stepVal = 10f);

    companion object {
        fun fromTwCode(code: Int): RadioBand =
            entries.firstOrNull { it.twCode == code } ?: FM1
    }
}

data class TunerStatusFlags(
    val stereoLocked: Boolean,
    val scanning: Boolean,
    val locMode: Boolean,
    val stereoIndicator: Boolean
)

/**
 * Pure protocol conversions and station name lookup for Topway T100 tuners.
 */
object TopwayRadioProtocol {
    val OPEN_SERVICE_IDS: ShortArray = shortArrayOf(
        0x0109, 0x010a, 0x0112, 0x0201, 0x0203,
        0x0301, 0x0401, 0x0402, 0x0404, 0x0405, 0x0406,
        0x9e00.toShort(), 0x9e01.toShort()
    )

    fun mhzToTwRaw(mhz: Float): Int =
        (mhz * 100f).roundToInt().coerceIn(8750, 10800)

    fun twRawToMhz(raw: Int): Float =
        raw.coerceIn(8750, 10800) / 100f

    fun khzToTwRaw(khz: Float): Int =
        khz.roundToInt().coerceIn(522, 1710)

    fun parseStatusFlags(mask: Int): TunerStatusFlags = TunerStatusFlags(
        stereoLocked = (mask and 0x02) == 0x02,
        scanning = (mask and 0x04) == 0x04,
        locMode = (mask and 0x08) == 0x08,
        stereoIndicator = (mask and 0x10) == 0x10
    )

    fun formatFrequency(band: RadioBand, freqValue: Float): String {
        return if (band.isAm) {
            "${freqValue.roundToInt()} kHz"
        } else {
            String.format(Locale.US, "%.1f MHz", freqValue)
        }
    }

    /**
     * Parses driver keypad inputs like "93.9", "93,9", "939", "1009", or AM "980".
     */
    fun parseDirectFrequencyInput(input: String, currentBand: RadioBand): Pair<RadioBand, Float>? {
        val normalized = input.trim().replace(',', '.')
        if (normalized.isEmpty()) return null

        val numeric = normalized.toFloatOrNull() ?: return null
        if (normalized.contains('.')) {
            val fmVal = ((numeric * 10f).roundToInt() / 10f)
            if (fmVal in 87.5f..108.0f) {
                val targetBand = if (currentBand == RadioBand.FM2) RadioBand.FM2 else RadioBand.FM1
                return targetBand to fmVal
            }
            return null
        }

        val intVal = numeric.roundToInt()
        return when {
            intVal in 88..108 -> {
                val targetBand = if (currentBand == RadioBand.FM2) RadioBand.FM2 else RadioBand.FM1
                targetBand to intVal.toFloat()
            }
            intVal in 875..1080 -> {
                val targetBand = if (currentBand == RadioBand.FM2) RadioBand.FM2 else RadioBand.FM1
                targetBand to (intVal / 10f)
            }
            intVal in 520..1710 && currentBand.isAm -> RadioBand.AM to intVal.toFloat()
            intVal in 8750..10800 -> {
                val targetBand = if (currentBand == RadioBand.FM2) RadioBand.FM2 else RadioBand.FM1
                targetBand to (intVal / 100f)
            }
            intVal in 520..1710 -> RadioBand.AM to intVal.toFloat()
            else -> null
        }
    }

    fun lookupKnownStationName(freqMhz: Float): String? =
        RadioDirectory.nameFor(false, freqMhz)
}

/**
 * Safe reflection bridge to Topway T100 `android.tw.john.TWUtil` (`/dev/tw`).
 * Compiles on standard Android SDK and gracefully degrades on non-Topway emulators/devices.
 */
class TopwayRadioBridge(
    private val listener: Listener
) {
    interface Listener {
        fun onHardwareAvailabilityChanged(available: Boolean, status: String)
        fun onStatusFlags(flags: TunerStatusFlags)
        fun onBandChanged(band: RadioBand)
        fun onFrequencyChanged(bandHintIsAm: Boolean, value: Float, psName: String?)
        fun onSignalOrPty(value: Int)
        fun onPresetIndexChanged(slotIndex: Int)
        fun onPresetSlotReported(slotIndex: Int, rawFreq: Int, label: String?)
        fun onRdsUpdate(af: Boolean?, ta: Boolean?, reg: Boolean?, radioText: String?)
    }

    companion object {
        private const val TAG = "TopwayRadioBridge"
        private const val HANDLER_NAME = "CentralisRadio"
    }

    private var handlerThread: HandlerThread? = null
    private var handler: Handler? = null
    private var twUtilInstance: Any? = null
    private var openMethod: Method? = null
    private var addHandlerMethod: Method? = null
    private var removeHandlerMethod: Method? = null
    private var startMethod: Method? = null
    private var stopMethod: Method? = null
    private var closeMethod: Method? = null
    private var writeTwoIntMethod: Method? = null
    private var writeThreeIntMethod: Method? = null

    @Volatile
    var isHardwareConnected: Boolean = false
        private set

    @Volatile
    var diagnosticStatus: String = "Não inicializado"
        private set

    private var lastReportedBand: RadioBand = RadioBand.FM1

    @Synchronized
    fun connect(): Boolean {
        if (isHardwareConnected && twUtilInstance != null) return true
        return try {
            val clazz = Class.forName("android.tw.john.TWUtil")
            val ctor = runCatching { clazz.getConstructor(Int::class.javaPrimitiveType) }.getOrNull()
            val instance = if (ctor != null) {
                ctor.newInstance(1)
            } else {
                clazz.getConstructor().newInstance()
            }

            openMethod = clazz.getMethod("open", ShortArray::class.java)
            addHandlerMethod = clazz.getMethod("addHandler", String::class.java, Handler::class.java)
            removeHandlerMethod = runCatching { clazz.getMethod("removeHandler", String::class.java) }.getOrNull()
            startMethod = clazz.getMethod("start")
            stopMethod = runCatching { clazz.getMethod("stop") }.getOrNull()
            closeMethod = runCatching { clazz.getMethod("close") }.getOrNull()
            writeTwoIntMethod = clazz.getMethod("write", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            writeThreeIntMethod = clazz.getMethod(
                "write",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType
            )

            val rc = (openMethod?.invoke(instance, TopwayRadioProtocol.OPEN_SERVICE_IDS) as? Int) ?: -1
            if (rc != 0) {
                diagnosticStatus = "TWUtil.open(/dev/tw) retornou código $rc"
                isHardwareConnected = false
                listener.onHardwareAvailabilityChanged(false, diagnosticStatus)
                return false
            }

            val ht = HandlerThread("CentralisTWRadio").apply { start() }
            val h = Handler(ht.looper) { msg ->
                handleIncomingMessage(msg)
                true
            }
            handlerThread = ht
            handler = h
            twUtilInstance = instance

            addHandlerMethod?.invoke(instance, HANDLER_NAME, h)
            startMethod?.invoke(instance)

            isHardwareConnected = true
            diagnosticStatus = "Topway T100 /dev/tw ativo"
            listener.onHardwareAvailabilityChanged(true, diagnosticStatus)

            // Sync initial tuner/MCU state matching com.tw.radio initialization
            write2(0x0109, 0xff)
            write2(0x010a, 0xff)
            write2(0x0301, 0xff)
            write2(0x0112, 0xff)
            write2(0x0406, 0)
            write2(0x0401, 0xff)
            write2(0x0404, 0xff)
            write2(0x0203, 0xff)
            true
        } catch (t: Throwable) {
            isHardwareConnected = false
            diagnosticStatus = "Hardware Topway ausente (${t.javaClass.simpleName})"
            Log.d(TAG, diagnosticStatus, t)
            listener.onHardwareAvailabilityChanged(false, diagnosticStatus)
            false
        }
    }

    fun activateAudio() {
        write2(0x9e00, 1)
        write3(0x9e11, 0xc0, 1)
    }

    fun deactivateAudio() {
        write2(0x9e00, 0x81)
        write3(0x9e11, 0xc0, 0x81)
    }

    /**
     * AUX / AV-in audio source, exactly as the factory `com.tw.auxin` does it: on resume
     * `write(40448, 7)` + `write(769, 192, 7)`; on leave `write(40448, 135)` + `write(40465, 192, 135)`.
     */
    fun activateAux() {
        write2(0x9e00, 7)
        write3(0x0301, 0xc0, 7)
    }

    fun deactivateAux() {
        write2(0x9e00, 0x87)
        write3(0x9e11, 0xc0, 0x87)
    }

    fun setBand(band: RadioBand) {
        lastReportedBand = band
        write3(0x0401, 5, band.twCode)
    }

    fun tuneDirect(band: RadioBand, freqValue: Float) {
        lastReportedBand = band
        val raw = if (band.isAm) {
            TopwayRadioProtocol.khzToTwRaw(freqValue)
        } else {
            TopwayRadioProtocol.mhzToTwRaw(freqValue)
        }
        write3(0x0402, 0xff, raw)
    }

    fun stepDown() {
        write3(0x0401, 1, 0)
    }

    fun stepUp() {
        write3(0x0401, 1, 1)
    }

    fun seekPrev() {
        write3(0x0401, 2, 0)
    }

    fun seekNext() {
        write3(0x0401, 2, 1)
    }

    fun startAutoScan() {
        write3(0x0401, 0, 0)
    }

    fun setLocMode(enabled: Boolean) {
        write3(0x0401, 4, if (enabled) 1 else 0)
    }

    fun setRdsAf(enabled: Boolean) {
        write3(0x0404, 0, if (enabled) 1 else 0)
    }

    fun setRdsTa(enabled: Boolean) {
        write3(0x0404, 1, if (enabled) 1 else 0)
    }

    fun setRdsReg(enabled: Boolean) {
        write3(0x0404, 3, if (enabled) 1 else 0)
    }

    fun selectPresetSlot(slotIndex: Int, band: RadioBand) {
        write3(0x0402, slotIndex.coerceIn(0, 17), band.twCode)
    }

    fun savePresetSlot(slotIndex: Int) {
        write3(0x0401, 8, slotIndex.coerceIn(0, 17))
    }

    @Synchronized
    fun shutdown() {
        runCatching {
            val inst = twUtilInstance ?: return@runCatching
            removeHandlerMethod?.invoke(inst, HANDLER_NAME)
            stopMethod?.invoke(inst)
            closeMethod?.invoke(inst)
        }
        runCatching { handlerThread?.quitSafely() }
        handlerThread = null
        handler = null
        twUtilInstance = null
        isHardwareConnected = false
    }

    private fun write2(what: Int, arg1: Int): Int {
        val inst = twUtilInstance ?: return -1
        return runCatching {
            (writeTwoIntMethod?.invoke(inst, what, arg1) as? Int) ?: -1
        }.getOrElse { -1 }
    }

    private fun write3(what: Int, arg1: Int, arg2: Int): Int {
        val inst = twUtilInstance ?: return -1
        return runCatching {
            (writeThreeIntMethod?.invoke(inst, what, arg1, arg2) as? Int) ?: -1
        }.getOrElse { -1 }
    }

    private fun handleIncomingMessage(msg: Message) {
        when (msg.what) {
            0x0401 -> {
                when (msg.arg1) {
                    0 -> listener.onStatusFlags(TopwayRadioProtocol.parseStatusFlags(msg.arg2))
                    1 -> {
                        val b = RadioBand.fromTwCode(msg.arg2)
                        lastReportedBand = b
                        listener.onBandChanged(b)
                    }
                    2 -> {
                        val raw = msg.arg2
                        val psName = (msg.obj as? String)?.trim()?.takeIf { it.isNotEmpty() }
                        if (raw >= 5000) {
                            listener.onFrequencyChanged(false, TopwayRadioProtocol.twRawToMhz(raw), psName)
                        } else if (raw in 500..2000) {
                            listener.onFrequencyChanged(true, raw.toFloat(), psName)
                        }
                    }
                    3 -> listener.onSignalOrPty(msg.arg2)
                    4 -> listener.onPresetIndexChanged(msg.arg2)
                }
            }
            0x0402 -> {
                val slotIdx = msg.arg1 and 0xff
                val rawFreq = msg.arg2
                val label = (msg.obj as? String)?.trim()?.takeIf { it.isNotEmpty() }
                if (rawFreq > 0 && slotIdx in 0..23) {
                    listener.onPresetSlotReported(slotIdx, rawFreq, label)
                }
            }
            0x0404 -> {
                val af = (msg.arg2 and 0x40) == 0x40
                val ta = (msg.arg2 and 0x20) == 0x20
                val reg = (msg.arg2 and 0x04) == 0x04
                val rt = (msg.obj as? String)?.trim()?.takeIf { it.isNotEmpty() }
                listener.onRdsUpdate(af = af, ta = ta, reg = reg, radioText = rt)
            }
        }
    }
}
