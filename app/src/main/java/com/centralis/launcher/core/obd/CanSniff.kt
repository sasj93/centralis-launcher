package com.centralis.launcher.core.obd

/**
 * Finding the steering angle on the car's CAN bus by listening (never sending frames to the car):
 * record every broadcast message with the wheel still, then while the driver turns it, and see
 * which bytes only move in the second recording.
 */
object CanSniff {
    /** One raw monitor line ("ATH1, ATS0, ATCAF0"): id + payload hex, or null for noise. */
    fun parseLine(raw: String, idChars: Int): Pair<String, String>? {
        val l = raw.trim().replace(" ", "").uppercase()
        if (l.length < idChars + 2 || l.length > idChars + 16) return null
        if (!l.all { it in '0'..'9' || it in 'A'..'F' }) return null
        val data = l.substring(idChars)
        if (data.length % 2 != 0) return null
        return l.substring(0, idChars) to data
    }

    fun parse(dump: String, idChars: Int): List<Pair<String, String>> =
        dump.split('\r', '\n').mapNotNull { parseLine(it, idChars) }

    data class Candidate(
        val id: String,
        /** Index of the first byte of the value (it may span this byte and the next). */
        val byteIndex: Int,
        val stillDistinct: Int,
        val turningDistinct: Int,
        /** Smallest and largest value seen while turning (two bytes, big-endian, signed). */
        val min: Int, val max: Int,
        val samples: List<String>
    ) {
        val span: Int get() = max - min
    }

    private fun bytes(hex: String): IntArray = IntArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16) }

    /**
     * Bytes that sit (almost) still with the wheel still and take many values while it turns.
     * Counters and checksums change in both recordings and are dropped; so are bytes that barely
     * move. Best candidates first.
     */
    fun analyse(still: Map<String, List<String>>, turning: Map<String, List<String>>): List<Candidate> {
        val out = ArrayList<Candidate>()
        for ((id, frames) in turning) {
            if (frames.size < 4) continue
            val rest = still[id].orEmpty()
            val len = frames.minOf { it.length / 2 }
            for (i in 0 until len) {
                val turnVals = frames.map { bytes(it)[i] }
                val stillVals = rest.filter { it.length / 2 > i }.map { bytes(it)[i] }
                val td = turnVals.toSet().size
                val sd = stillVals.toSet().size
                if (td < 5) continue                              // barely moves
                if (rest.size >= 3 && sd > maxOf(2, td / 3)) continue   // moves by itself: counter, checksum, engine
                val wide = frames.map { f ->
                    val b = bytes(f)
                    val v = (b[i] shl 8) or (if (i + 1 < b.size) b[i + 1] else 0)
                    if (v >= 0x8000) v - 0x10000 else v
                }
                out += Candidate(id, i, sd, td, wide.min(), wide.max(), frames.distinct().take(6))
            }
        }
        return out.sortedWith(compareByDescending<Candidate> { it.turningDistinct - it.stillDistinct * 3 }.thenByDescending { it.span })
    }

    fun report(protoIds: Map<String, Int>, still: Map<String, List<String>>, turning: Map<String, List<String>>, found: List<Candidate>): String = buildString {
        append("Mensagens vistas na rede: ").append(protoIds.entries.joinToString { "${it.key}: ${it.value} IDs" }).append('\n')
        append("Amostras: parado ${still.values.sumOf { it.size }} quadros em ${still.size} IDs; girando ${turning.values.sumOf { it.size }} quadros em ${turning.size} IDs\n")
        if (found.isEmpty()) append("Nenhum byte mudou só com o volante.\n")
        for (c in found.take(12)) {
            append("CANDIDATO id=${c.id} byte=${c.byteIndex}: parado ${c.stillDistinct} valores, girando ${c.turningDistinct} valores, faixa ${c.min}..${c.max}\n")
            append("   ex.: ").append(c.samples.joinToString(" ")).append('\n')
        }
        append("--- todos os IDs (girando)\n")
        for ((id, f) in turning.toSortedMap()) append("$id n=${f.size} ex=${f.distinct().take(3).joinToString(" ")}\n")
    }
}
