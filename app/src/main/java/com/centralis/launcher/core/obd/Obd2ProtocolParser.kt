package com.centralis.launcher.core.obd

import java.util.Locale

data class ReadinessMonitor(
    val name: String,
    val supported: Boolean,
    val complete: Boolean
)

data class MonitorReadinessStatus(
    val milOn: Boolean,
    val confirmedDtcCount: Int,
    val isSparkIgnition: Boolean,
    val monitors: List<ReadinessMonitor>
)

data class FreezeFrameSnapshot(
    val dtcCode: String = "",
    val loadPercent: Int? = null,
    val coolantTempC: Int? = null,
    val rpm: Int? = null,
    val speedKmh: Int? = null
)

data class FuelSystemStatus(
    val code: Int,
    val label: String,
    val isDecelFuelCut: Boolean,
    val hasSystemFault: Boolean
)

/**
 * Full SAE J1979 / ELM327 v1.5 protocol parser with ISO-TP multi-frame reassembly,
 * supported PID bitmask decoding, Mode 01/02/03/07/0A/09 parsers, and Readiness Monitors.
 */
object Obd2ProtocolParser {

    /**
     * Reassembles ELM327 single-frame or ISO-TP multi-frame hex payloads into a continuous byte stream.
     * Handles both `014\r0: 49 02 01 ...\r1: ...\r2: ...` and plain `41 0C 1A F8`.
     */
    fun extractCleanHexBytes(raw: String): String {
        val upper = raw.uppercase(Locale.US)
            .replace(">", "")
            .replace("\r", "\n")
            .trim()

        if (upper.isBlank() ||
            upper.contains("NO DATA") ||
            upper.contains("UNABLE") ||
            upper.contains("ERROR") ||
            upper.contains("STOPPED")
        ) {
            return ""
        }

        val hexBuffer = StringBuilder()
        for (msg in splitMessages(upper)) {
            for (v in msg.bytes) hexBuffer.append(String.format(Locale.US, "%02X", v))
        }
        return hexBuffer.toString()
    }

    /**
     * One ECU answer as printed by the ELM327 (headers off, CAF on): either a single-frame line
     * (`43 01 01 33`) or an ISO-TP group (`00A` length line + `0:` `1:` ... lines).
     * [declaredLength] is the ISO-TP length line when present. [bytes] keeps everything printed
     * (as extractCleanHexBytes always did); [payload] is truncated to the declared length, so the
     * padding bytes some ECUs/clones print in the last consecutive frame are dropped.
     */
    data class ObdMessage(val bytes: List<Int>, val multiFrame: Boolean, val declaredLength: Int?) {
        val payload: List<Int>
            get() = if (declaredLength != null && declaredLength in 1 until bytes.size) bytes.subList(0, declaredLength) else bytes
    }

    private val HEX_ONLY = Regex("^[0-9A-F]+$")
    private val LENGTH_LINE = Regex("^[0-9A-F]{3}$")
    private val INDEX_LINE = Regex("^[0-9A-F]:")
    private val CONTROL_OR_SPACE = Regex("[\\s\\x00-\\x1F\\x7F]")

    /**
     * Splits a raw ELM327 answer into messages. Lines that are not pure hex ("SEARCHING...",
     * "OK", "?", "BUFFER FULL", "ELM327 v1.5" from a reset, ...) are ignored; error detection
     * on the whole answer is the caller's job.
     */
    fun splitMessages(raw: String): List<ObdMessage> {
        val lines = raw.uppercase(Locale.US)
            .replace(">", "")
            .replace("\r", "\n")
            .lines()
            // Drop spaces, tabs and stray control bytes (NULs seen on BLE clones) before matching.
            .map { it.replace(CONTROL_OR_SPACE, "").removePrefix("SEARCHING...") }
            .filter { it.isNotEmpty() }

        val out = mutableListOf<ObdMessage>()
        var group: MutableList<Int>? = null
        var groupLen: Int? = null

        fun toBytes(hex: String): List<Int> = (0 until hex.length / 2).map { hex.substring(it * 2, it * 2 + 2).toInt(16) }
        fun flush() {
            val g = group ?: return
            if (g.isNotEmpty()) out += ObdMessage(g.toList(), multiFrame = true, declaredLength = groupLen)
            group = null
            groupLen = null
        }

        for (line in lines) {
            when {
                LENGTH_LINE.matches(line) -> {
                    // ISO-TP total byte count (e.g. "014"): starts a new multi-frame group
                    flush()
                    group = mutableListOf()
                    groupLen = line.toInt(16)
                }
                INDEX_LINE.containsMatchIn(line) -> {
                    val content = line.substring(2)
                    if (!HEX_ONLY.matches(content) || content.length % 2 != 0) continue
                    // A clone may omit the length line: frame "0:" then starts the group itself.
                    if (group == null || (line[0] == '0' && group!!.isNotEmpty() && groupLen == null)) {
                        flush()
                        group = mutableListOf()
                    }
                    group!!.addAll(toBytes(content))
                }
                HEX_ONLY.matches(line) && line.length % 2 == 0 -> {
                    flush()
                    out += ObdMessage(toBytes(line), multiFrame = false, declaredLength = null)
                }
                else -> Unit // non-hex status/junk line
            }
        }
        flush()
        return out
    }

    fun parseSupportedPids(raw: String, basePidOffset: Int): Set<Int> {
        val header = String.format(Locale.US, "41%02X", basePidOffset)
        val bytes = extractHeaderBytes(raw, header, 4) ?: return emptySet()
        val mask = (bytes[0].toLong() shl 24) or
            (bytes[1].toLong() shl 16) or
            (bytes[2].toLong() shl 8) or
            bytes[3].toLong()

        val supported = mutableSetOf<Int>()
        for (bit in 0 until 32) {
            if (((mask ushr (31 - bit)) and 1L) == 1L) {
                supported.add(basePidOffset + bit + 1)
            }
        }
        return supported
    }

    fun parseMonitorStatus0101(raw: String): MonitorReadinessStatus? {
        val b = extractHeaderBytes(raw, "4101", 4) ?: return null
        val milOn = (b[0] and 0x80) != 0
        val dtcCount = b[0] and 0x7F
        val isCompression = (b[1] and 0x08) != 0

        val monitors = buildList {
            // Byte B lower 3 bits: continuous monitors (support = bits 0..2, incomplete = bits 4..6)
            add(ReadinessMonitor("Falha Ignição (Misfire)", (b[1] and 0x01) != 0, (b[1] and 0x10) == 0))
            add(ReadinessMonitor("Sistema Combustível", (b[1] and 0x02) != 0, (b[1] and 0x20) == 0))
            add(ReadinessMonitor("Componentes Gerais", (b[1] and 0x04) != 0, (b[1] and 0x40) == 0))

            // Byte C = support flags, Byte D = 0 means complete / 1 means incomplete
            val labels = if (!isCompression) {
                listOf(
                    0 to "Catalisador",
                    1 to "Catalisador Aquecido",
                    2 to "Sistema EVAP",
                    3 to "Ar Secundário",
                    5 to "Sonda Lambda (O2)",
                    6 to "Aquecedor Sonda O2",
                    7 to "Sistema EGR / VVT"
                )
            } else {
                listOf(
                    0 to "Catalisador NMHC",
                    1 to "Monitor NOx / SCR",
                    3 to "Pressão Turbo",
                    5 to "Sensor Gases Escape",
                    6 to "Filtro Partículas (DPF)",
                    7 to "Sistema EGR / VVT"
                )
            }
            labels.forEach { (bit, name) ->
                val sup = ((b[2] ushr bit) and 1) == 1
                val comp = ((b[3] ushr bit) and 1) == 0
                add(ReadinessMonitor(name, sup, comp))
            }
        }
        return MonitorReadinessStatus(
            milOn = milOn,
            confirmedDtcCount = dtcCount,
            isSparkIgnition = !isCompression,
            monitors = monitors
        )
    }

    fun parseEngineLoadPercent(raw: String): Int? =
        extractHeaderBytes(raw, "4104", 1)?.let { (it[0] * 100) / 255 }

    fun parseFuelSystemStatus0103(raw: String): FuelSystemStatus? {
        val b = extractHeaderBytes(raw, "4103", 2) ?: return null
        val code = b[0]
        return when (code) {
            0 -> FuelSystemStatus(0, "Motor Desligado", isDecelFuelCut = false, hasSystemFault = false)
            1 -> FuelSystemStatus(1, "Malha Aberta (Aquecendo)", isDecelFuelCut = false, hasSystemFault = false)
            2 -> FuelSystemStatus(2, "Malha Fechada (Sonda O2)", isDecelFuelCut = false, hasSystemFault = false)
            4 -> FuelSystemStatus(4, "Corte Combustível (DFCO) / Carga", isDecelFuelCut = true, hasSystemFault = false)
            8 -> FuelSystemStatus(8, "Malha Aberta (Falha Sistema)", isDecelFuelCut = false, hasSystemFault = true)
            16 -> FuelSystemStatus(16, "Malha Fechada (Com Falha O2)", isDecelFuelCut = false, hasSystemFault = true)
            else -> FuelSystemStatus(code, "Status $code", isDecelFuelCut = false, hasSystemFault = false)
        }
    }

    fun parseObdStandard011C(raw: String): String? {
        val b = extractHeaderBytes(raw, "411C", 1) ?: return null
        return when (b[0]) {
            1 -> "OBD-II (CARB)"
            2 -> "OBD (EPA)"
            3 -> "OBD + OBD-II"
            6 -> "EOBD (Europa)"
            7 -> "EOBD + OBD-II"
            10 -> "JOBD (Japão)"
            17 -> "EMD"
            28 -> "OBDBr-1 (Brasil)"
            29 -> "OBDBr-2 (Brasil)"
            30 -> "KOBD"
            33 -> "OBDBr-3 (Brasil)"
            else -> "OBD Padrão #${b[0]}"
        }
    }

    fun parseCatalystTempB1S1C(raw: String): Float? =
        extractHeaderBytes(raw, "413C", 2)?.let { (((it[0] * 256) + it[1]) / 10f) - 40f }

    fun parseEthanolPercent0152(raw: String): Float? =
        extractHeaderBytes(raw, "4152", 1)?.let { (it[0] * 100f) / 255f }

    fun parseCoolantTempC(raw: String): Int? =
        extractHeaderBytes(raw, "4105", 1)?.let { it[0] - 40 }

    fun parseShortTermFuelTrimB1(raw: String): Float? = parseFuelTrim(raw, "4106")
    fun parseLongTermFuelTrimB1(raw: String): Float? = parseFuelTrim(raw, "4107")
    fun parseShortTermFuelTrimB2(raw: String): Float? = parseFuelTrim(raw, "4108")
    fun parseLongTermFuelTrimB2(raw: String): Float? = parseFuelTrim(raw, "4109")

    private fun parseFuelTrim(raw: String, header: String): Float? {
        val b = extractHeaderBytes(raw, header, 1) ?: return null
        return ((b[0] - 128) * 100f) / 128f
    }

    fun parseFuelPressureKpa(raw: String): Int? =
        extractHeaderBytes(raw, "410A", 1)?.let { it[0] * 3 }

    fun parseMapKpa(raw: String): Int? =
        extractHeaderBytes(raw, "410B", 1)?.let { it[0] }

    fun parseRpm(raw: String): Int? =
        extractHeaderBytes(raw, "410C", 2)?.let { ((it[0] * 256) + it[1]) / 4 }

    fun parseSpeedKmh(raw: String): Int? =
        extractHeaderBytes(raw, "410D", 1)?.let { it[0] }

    fun parseTimingAdvanceDeg(raw: String): Float? =
        extractHeaderBytes(raw, "410E", 1)?.let { (it[0] / 2f) - 64f }

    fun parseIntakeAirTempC(raw: String): Int? =
        extractHeaderBytes(raw, "410F", 1)?.let { it[0] - 40 }

    fun parseMafGramsPerSec(raw: String): Float? =
        extractHeaderBytes(raw, "4110", 2)?.let { ((it[0] * 256) + it[1]) / 100f }

    fun parseThrottlePercent(raw: String): Int? =
        extractHeaderBytes(raw, "4111", 1)?.let { (it[0] * 100) / 255 }

    fun parseO2VoltageB1S1(raw: String): Float? =
        extractHeaderBytes(raw, "4114", 2)?.let { it[0] / 200f }

    fun parseO2VoltageB1S2(raw: String): Float? =
        extractHeaderBytes(raw, "4115", 2)?.let { it[0] / 200f }

    /**
     * Wideband O2 Sensor Bank 1 Sensor 1 (PID 0124): returns Pair(equivalenceRatioLambda, voltage).
     */
    fun parseO2WidebandLambda0124(raw: String): Pair<Float, Float>? =
        extractHeaderBytes(raw, "4124", 4)?.let { b ->
            val lambda = ((b[0] * 256) + b[1]) * 2f / 65536f
            val voltage = ((b[2] * 256) + b[3]) * 8f / 65536f
            lambda to voltage
        }

    /**
     * Wideband O2 Sensor Bank 1 Sensor 1 current (PID 0134): returns Pair(equivalenceRatioLambda, currentMa).
     */
    /** PID 0144: commanded air/fuel equivalence ratio (lambda) = (256A + B) / 32768. */
    fun parseCommandedLambda0144(raw: String): Float? =
        extractHeaderBytes(raw, "4144", 2)?.let { b -> ((b[0] * 256) + b[1]) / 32768f }
            ?.takeIf { it in 0.3f..2.0f }

    fun parseO2WidebandLambda0134(raw: String): Pair<Float, Float>? =
        extractHeaderBytes(raw, "4134", 4)?.let { b ->
            val lambda = ((b[0] * 256) + b[1]) * 2f / 65536f
            val currentMa = (((b[2] * 256) + b[3]) / 256f) - 128f
            lambda to currentMa
        }

    /**
     * 2013 Honda Fit 1.4 LX 5-speed manual: gear ratios 3.307 / 1.869 / 1.235 / 0.923 / 0.767,
     * final drive 4.625, tyre 175/65 R15 (rolling circumference ~1.879 m).
     * km/h per 1000 rpm = 60 * C / (gear * final).
     */
    val HONDA_FIT_KMH_PER_1000RPM: FloatArray = floatArrayOf(3.307f, 1.869f, 1.235f, 0.923f, 0.767f)
        .map { g -> (60f * 1.879f) / (g * 4.625f) }
        .toFloatArray()

    /**
     * Gear from RPM and ECU speed. Returns "N" when the ratio matches no gear (clutch pressed,
     * neutral while rolling) instead of guessing the closest one.
     */
    fun estimateHondaFitGear(rpm: Int, speedKmh: Int): String {
        if (rpm < 400) return "--"
        if (speedKmh < 4) return "N"
        val ratio = speedKmh.toFloat() / (rpm / 1000f)
        var best = 0
        var bestErr = Float.MAX_VALUE
        HONDA_FIT_KMH_PER_1000RPM.forEachIndexed { i, v ->
            val err = kotlin.math.abs(ratio - v) / v
            if (err < bestErr) { bestErr = err; best = i }
        }
        // VSS resolution is 1 km/h: allow more slack at very low speed.
        val tolerance = if (speedKmh < 15) 0.22f else 0.12f
        return if (bestErr <= tolerance) "${best + 1}ª" else "N"
    }

    fun parseRunTimeSeconds(raw: String): Int? =
        extractHeaderBytes(raw, "411F", 2)?.let { (it[0] * 256) + it[1] }

    fun parseDistanceWithMilKm(raw: String): Int? =
        extractHeaderBytes(raw, "4121", 2)?.let { (it[0] * 256) + it[1] }

    fun parseFuelLevelPercent(raw: String): Float? =
        extractHeaderBytes(raw, "412F", 1)?.let { (it[0] * 100f) / 255f }

    fun parseDistanceSinceClearKm(raw: String): Int? =
        extractHeaderBytes(raw, "4131", 2)?.let { (it[0] * 256) + it[1] }

    fun parseBarometricKpa(raw: String): Int? =
        extractHeaderBytes(raw, "4133", 1)?.let { it[0] }

    fun parseEcuVoltage(raw: String): Float? =
        extractHeaderBytes(raw, "4142", 2)?.let { ((it[0] * 256) + it[1]) / 1000f }

    fun parseAmbientTempC(raw: String): Int? =
        extractHeaderBytes(raw, "4146", 1)?.let { it[0] - 40 }

    fun parseOilTempC(raw: String): Int? =
        extractHeaderBytes(raw, "415C", 1)?.let { it[0] - 40 }

    fun parseEngineFuelRateLitersPerHour(raw: String): Float? =
        extractHeaderBytes(raw, "415E", 2)?.let { ((it[0] * 256) + it[1]) / 20f }

    fun parseBatteryVoltage(raw: String): Float? {
        val match = Regex("""(\d{1,2}\.\d{1,2})""").find(raw) ?: return null
        return match.groupValues[1].toFloatOrNull()
    }

    fun parseDtcCodes(raw: String, modeResponseHex: String, category: DtcCategory): List<DtcCode> =
        readDtcResponse(raw, modeResponseHex, category).codes

    enum class DtcReadOutcome {
        /** At least one DTC decoded. */
        CODES,
        /** Valid answer with zero DTCs (e.g. `43 00`). */
        NONE,
        /** `NO DATA` or negative response 7F: nothing stored, or the mode is not supported (Honda often for 0A). */
        NO_DATA,
        /** Timeout, `?`, `CAN ERROR`, `BUFFER FULL`, `STOPPED`, unexpected bytes: the result is unknown. */
        ERROR
    }

    data class DtcReadResult(
        val outcome: DtcReadOutcome,
        val codes: List<DtcCode> = emptyList(),
        /** Sum of the CAN count bytes, when the ECU sent them. */
        val reportedCount: Int? = null
    )

    private val DTC_ERROR_TOKENS = listOf("ERROR", "UNABLE", "STOPPED", "BUFFER FULL", "BUS BUSY", "LV RESET", "ACT ALERT")

    /**
     * Mode 03 / 07 / 0A answer. On CAN each ECU answers `43 NN [hi lo]*NN` (NN = DTC count),
     * possibly ISO-TP multi-frame; on K-line / some clones the count byte is missing and frames
     * carry 3 pairs padded with `00 00`. Each ECU message is parsed on its own so a second
     * `43 00` line is never read as a DTC.
     */
    fun readDtcResponse(raw: String, modeResponseHex: String, category: DtcCategory): DtcReadResult {
        val upper = raw.uppercase(Locale.US)
        val mode = modeResponseHex.toInt(16)
        if (upper.contains("NO DATA")) return DtcReadResult(DtcReadOutcome.NO_DATA)
        if (DTC_ERROR_TOKENS.any { upper.contains(it) }) return DtcReadResult(DtcReadOutcome.ERROR)

        val messages = splitMessages(upper)
        val codes = LinkedHashMap<String, DtcCode>()
        var reported: Int? = null
        var valid = false
        var negative = false
        for (msg in messages) {
            val bytes = msg.payload
            if (bytes.size >= 2 && bytes[0] == 0x7F && bytes[1] == mode - 0x40) { negative = true; continue }
            if (bytes.isEmpty() || bytes[0] != mode) continue
            valid = true
            val data = bytes.subList(1, bytes.size)
            // Odd byte count = count byte + pairs (CAN). A multi-frame group without the ISO-TP
            // length line may end in padding, so trust its leading count byte when it fits.
            val hasCount = data.size % 2 == 1 ||
                (msg.multiFrame && msg.declaredLength == null && data.isNotEmpty() && data[0] * 2 + 1 <= data.size)
            var pairs = (data.size - (if (hasCount) 1 else 0)) / 2
            if (hasCount) {
                val n = data[0]
                reported = (reported ?: 0) + n
                if (n < pairs) pairs = n
            }
            val start = if (hasCount) 1 else 0
            for (p in 0 until pairs) {
                val b1 = data[start + p * 2]
                val b2 = data[start + p * 2 + 1]
                if (b1 == 0 && b2 == 0) continue // padding
                val code = decodeTwoBytesToDtc(b1, b2)
                if (code !in codes) codes[code] = DtcDatabase.resolve(code, category)
            }
        }
        return when {
            codes.isNotEmpty() -> DtcReadResult(DtcReadOutcome.CODES, codes.values.toList(), reported)
            valid -> DtcReadResult(DtcReadOutcome.NONE, reportedCount = reported)
            negative -> DtcReadResult(DtcReadOutcome.NO_DATA)
            else -> DtcReadResult(DtcReadOutcome.ERROR)
        }
    }

    fun parseFreezeFrameDtc0202(raw: String): String? {
        val b = extractHeaderBytes(raw, "420200", 2)
            ?: extractHeaderBytes(raw, "4202", 2)
            ?: return null
        if (b[0] == 0 && b[1] == 0) return null
        return decodeTwoBytesToDtc(b[0], b[1])
    }

    fun parseFreezeFrameRpm(raw: String): Int? =
        extractHeaderBytes(raw, "420C00", 2)?.let { ((it[0] * 256) + it[1]) / 4 }
            ?: extractHeaderBytes(raw, "420C", 2)?.let { ((it[0] * 256) + it[1]) / 4 }

    fun parseFreezeFrameCoolant(raw: String): Int? =
        extractHeaderBytes(raw, "420500", 1)?.let { it[0] - 40 }
            ?: extractHeaderBytes(raw, "4205", 1)?.let { it[0] - 40 }

    fun parseFreezeFrameSpeed(raw: String): Int? =
        extractHeaderBytes(raw, "420D00", 1)?.let { it[0] }
            ?: extractHeaderBytes(raw, "420D", 1)?.let { it[0] }

    fun parseFreezeFrameLoad(raw: String): Int? =
        extractHeaderBytes(raw, "420400", 1)?.let { (it[0] * 100) / 255 }
            ?: extractHeaderBytes(raw, "4204", 1)?.let { (it[0] * 100) / 255 }

    /** One Mode 06 on-board monitor test result (SAE J1979 CAN format). */
    data class Mode06Test(val mid: Int, val tid: Int, val unitScaling: Int, val value: Int, val min: Int, val max: Int)

    /**
     * Mode 06 answer: 46 then repeated 9-byte records [MID][TID][UASID][TV hi lo][MIN hi lo][MAX hi lo].
     * Returns the records of [mid] (multi-frame ISO-TP answers are already joined by extractCleanHexBytes).
     */
    fun parseMode06(raw: String, mid: Int): List<Mode06Test> {
        val hex = extractCleanHexBytes(raw)
        val start = hex.indexOf("46" + String.format(Locale.US, "%02X", mid))
        if (start < 0) return emptyList()
        val out = mutableListOf<Mode06Test>()
        var pos = start + 2
        fun byte(at: Int) = hex.substring(at, at + 2).toInt(16)
        while (pos + 18 <= hex.length) {
            if (byte(pos) != mid) break
            out += Mode06Test(
                mid = mid, tid = byte(pos + 2), unitScaling = byte(pos + 4),
                value = byte(pos + 6) * 256 + byte(pos + 8),
                min = byte(pos + 10) * 256 + byte(pos + 12),
                max = byte(pos + 14) * 256 + byte(pos + 16)
            )
            pos += 18
        }
        return out
    }

    /** 06A0 bitmap -> set of supported MIDs A1..C0. */
    fun parseMode06SupportedA0(raw: String): Set<Int> {
        val hex = extractCleanHexBytes(raw)
        val i = hex.indexOf("46A0")
        if (i < 0 || i + 12 > hex.length) return emptySet()
        val bits = hex.substring(i + 4, i + 12).toLong(16)
        return (1..32).filter { bits and (1L shl (32 - it)) != 0L }.map { 0xA0 + it }.toSet()
    }

    fun parseVin0902(raw: String): String? {
        val compact = extractCleanHexBytes(raw)
        if (compact.isEmpty()) return null
        val idx = compact.indexOf("4902")
        if (idx == -1) return null

        // Format: 49 02 01 [17 ASCII bytes]
        var pos = idx + 4
        if (pos + 2 <= compact.length && compact.substring(pos, pos + 2) == "01") {
            pos += 2
        }
        val sb = StringBuilder(17)
        while (pos + 2 <= compact.length && sb.length < 17) {
            val byteVal = compact.substring(pos, pos + 2).toIntOrNull(16) ?: break
            pos += 2
            if (byteVal in 0x30..0x5A) { // ASCII 0-9, A-Z
                sb.append(byteVal.toChar())
            }
        }
        val vin = sb.toString()
        return if (vin.length >= 11) vin else null
    }

    private fun decodeTwoBytesToDtc(b1: Int, b2: Int): String {
        val prefix = when ((b1 ushr 6) and 0x03) {
            0 -> "P"
            1 -> "C"
            2 -> "B"
            else -> "U"
        }
        val d1 = (b1 ushr 4) and 0x03
        val d2 = b1 and 0x0F
        val d3 = (b2 ushr 4) and 0x0F
        val d4 = b2 and 0x0F
        return String.format(Locale.US, "%s%d%X%X%X", prefix, d1, d2, d3, d4)
    }

    /** Data-byte count of each SAE J1979 mode 01 PID (needed to walk multi-PID answers). */
    private val MODE01_LEN: Map<Int, Int> = HashMap<Int, Int>().apply {
        for (p in listOf(0x00, 0x20, 0x40, 0x60, 0x80, 0xA0, 0xC0, 0x01, 0x41)) put(p, 4)
        for (p in listOf(0x02, 0x03, 0x0C, 0x10, 0x1F, 0x21, 0x22, 0x23, 0x31, 0x32, 0x42, 0x43, 0x44, 0x4D, 0x4E,
            0x53, 0x54, 0x59, 0x5D, 0x5E)) put(p, 2)
        for (p in 0x14..0x1B) put(p, 2)
        for (p in 0x24..0x2B) put(p, 4)
        for (p in 0x34..0x3B) put(p, 4)
        for (p in 0x3C..0x3F) put(p, 2)
        for (p in 0x55..0x58) put(p, 2)
        put(0x4F, 4); put(0x50, 4)
        for (p in listOf(0x04, 0x05, 0x06, 0x07, 0x08, 0x09, 0x0A, 0x0B, 0x0D, 0x0E, 0x0F, 0x11, 0x12, 0x13, 0x1C,
            0x1D, 0x1E, 0x2C, 0x2D, 0x2E, 0x2F, 0x30, 0x33, 0x45, 0x46, 0x47, 0x48, 0x49, 0x4A, 0x4B, 0x4C, 0x51,
            0x52, 0x5A, 0x5B, 0x5C, 0x5F)) put(p, 1)
    }

    fun mode01DataLength(pid: Int): Int? = MODE01_LEN[pid]

    /**
     * Splits a CAN multi-PID answer (request `010C0D11`, answer `410C1AF80D3211A0`, possibly ISO-TP
     * multi-frame) into one single-PID answer per PID (`410C1AF8`, `410D32`, ...), so the existing
     * single-PID parsers work unchanged. Unknown/unrequested PIDs stop the walk safely.
     */
    fun splitMultiPid01(raw: String, requested: Collection<Int>): Map<Int, String> {
        val hex = extractCleanHexBytes(raw)
        if (hex.isEmpty()) return emptyMap()
        val bytes = (0 until hex.length / 2).mapNotNull { hex.substring(it * 2, it * 2 + 2).toIntOrNull(16) }
        val wanted = requested.toHashSet()
        val out = LinkedHashMap<Int, String>()
        var i = bytes.indexOf(0x41)
        if (i < 0) return emptyMap()
        i++
        while (i < bytes.size) {
            val pid = bytes[i]
            if (pid !in wanted) {
                // Another ECU's answer starts again with 0x41 (only possible with several ECUs).
                if (pid == 0x41) { i++; continue }
                break
            }
            val len = MODE01_LEN[pid] ?: break
            if (i + 1 + len > bytes.size) break
            if (!out.containsKey(pid)) {
                val sb = StringBuilder("41").append(String.format(Locale.US, "%02X", pid))
                for (k in 1..len) sb.append(String.format(Locale.US, "%02X", bytes[i + k]))
                out[pid] = sb.toString()
            }
            i += 1 + len
        }
        return out
    }

    private fun extractHeaderBytes(raw: String, headerHex: String, expectedBytes: Int): List<Int>? {
        val compact = extractCleanHexBytes(raw)
        if (compact.isEmpty()) return null
        val idx = compact.indexOf(headerHex)
        if (idx == -1) return null

        val start = idx + headerHex.length
        val needed = expectedBytes * 2
        if (compact.length < start + needed) return null

        val out = ArrayList<Int>(expectedBytes)
        for (i in 0 until expectedBytes) {
            val v = compact.substring(start + i * 2, start + i * 2 + 2).toIntOrNull(16) ?: return null
            out.add(v)
        }
        return out
    }
}
