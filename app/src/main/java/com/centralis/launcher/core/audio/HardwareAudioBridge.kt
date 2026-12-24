package com.centralis.launcher.core.audio

import android.os.Handler
import android.os.HandlerThread
import android.os.Message
import android.util.Log
import java.lang.reflect.Method

/**
 * TWUtil (`/dev/tw`) bridge for the head unit's hardware audio processor and MCU volume.
 *
 * Opens only 257 (EQ), 266 (MCU version / chip type), 515 (volume) and 770 (call state).
 * Every write goes through [writeAudio] / [setVolume] / [query]; nothing else can reach the MCU.
 * EQ writes are refused until the chip type is known and are clamped by the chip profile.
 * Rapid slider writes are coalesced per subcommand (last value wins, ~60 ms).
 */
class HardwareAudioBridge(private val listener: Listener) {

    interface Listener {
        fun onAvailability(available: Boolean, status: String)
        fun onChipDetected(code: Int?, family: AudioChipFamily, version: String)
        fun onEqSnapshot(snapshot: McuAudioSnapshot)
        fun onVolume(volume: McuVolume)
        fun onCallState(inCall: Boolean)
    }

    companion object {
        const val TAG = "CentralisAudio"
        private const val HANDLER_NAME = "CentralisAudio"
        private const val MSG_FLUSH = 0x7A01
        private const val COALESCE_MS = 60L
    }

    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var tw: Any? = null
    private var write2: Method? = null
    private var write3: Method? = null

    @Volatile var connected: Boolean = false
        private set
    @Volatile var profile: ChipProfile? = null
        private set

    private val pendingEq = LinkedHashMap<Int, Int>()

    @Synchronized
    fun connect(): Boolean {
        if (connected) return true
        return try {
            val clazz = Class.forName("android.tw.john.TWUtil")
            val inst = runCatching { clazz.getConstructor(Int::class.javaPrimitiveType).newInstance(1) }
                .getOrElse { clazz.getConstructor().newInstance() }
            val rc = clazz.getMethod("open", ShortArray::class.java).invoke(inst, McuAudioCodes.OPEN_IDS) as? Int ?: -1
            if (rc != 0) {
                Log.w(TAG, "TWUtil.open(audio) retornou $rc")
                listener.onAvailability(false, "TWUtil.open retornou $rc")
                return false
            }
            write2 = clazz.getMethod("write", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            write3 = clazz.getMethod("write", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            val ht = HandlerThread("CentralisTWAudio").apply { start() }
            val h = Handler(ht.looper) { msg -> onMessage(msg); true }
            clazz.getMethod("addHandler", String::class.java, Handler::class.java).invoke(inst, HANDLER_NAME, h)
            clazz.getMethod("start").invoke(inst)
            thread = ht
            handler = h
            tw = inst
            connected = true
            Log.i(TAG, "TWUtil áudio aberto (257/266/515/770)")
            listener.onAvailability(true, "MCU conectado")
            queryChip()
            query()
            queryVolume()
            true
        } catch (t: Throwable) {
            connected = false
            Log.i(TAG, "TWUtil indisponível: ${t.javaClass.simpleName}")
            listener.onAvailability(false, "Sem MCU Topway (${t.javaClass.simpleName})")
            false
        }
    }

    // ------------------------------------------------------------------ public write API

    /** write(266, 255): MCU replies what=266 arg1=0 obj=version string (chip type digit). */
    fun queryChip() = raw2(McuAudioCodes.MCU_INFO, McuAudioCodes.QUERY, "consulta versão/chip")

    /** write(257, 255): MCU replies what=257 obj=ByteArray with every EQ subcommand value. */
    fun query() = raw2(McuAudioCodes.EQ, McuAudioCodes.QUERY, "consulta estado EQ")

    /** write(515, 255): MCU replies what=515 arg1=level|mute<<31, arg2=max. */
    fun queryVolume() = raw2(McuAudioCodes.VOLUME, McuAudioCodes.QUERY, "consulta volume")

    /** Queues an EQ write; refused (logged) if the chip is unknown or [sub] is not mapped for it. */
    fun writeAudio(sub: Int, value: Int): Boolean {
        val p = profile
        if (p == null) {
            Log.w(TAG, "write(257,$sub,$value) recusado: chip ainda não identificado")
            return false
        }
        val enc = p.encodeWrite(sub, value)
        if (enc == null) {
            Log.w(TAG, "write(257,$sub,$value) recusado: subcomando não mapeado para ${p.family}")
            return false
        }
        val h = handler ?: return false
        synchronized(pendingEq) { pendingEq[enc.first] = enc.second }
        if (!h.hasMessages(MSG_FLUSH)) h.sendEmptyMessageDelayed(MSG_FLUSH, COALESCE_MS)
        return true
    }

    /** Sends a batch immediately, in the given order (used for presets / re-apply). */
    fun writeBatch(writes: List<Pair<Int, Int>>) {
        val h = handler ?: return
        h.post { writes.forEach { (s, v) -> sendEq(s, v) } }
    }

    fun setVolume(level: Int, max: Int) {
        val v = level.coerceIn(0, max.coerceIn(1, 100))
        raw3(McuAudioCodes.VOLUME, 1, v, "volume")
    }

    fun setMute(muted: Boolean) = raw3(McuAudioCodes.VOLUME, 0, if (muted) 1 else 0, "mute")

    fun release() {
        runCatching { tw?.javaClass?.getMethod("removeHandler", String::class.java)?.invoke(tw, HANDLER_NAME) }
        thread?.quitSafely()
        connected = false
    }

    // ------------------------------------------------------------------ internals

    private fun sendEq(sub: Int, value: Int) {
        val p = profile ?: return
        val enc = p.encodeWrite(sub, value) ?: run {
            Log.w(TAG, "write(257,$sub,$value) bloqueado no envio")
            return
        }
        raw3(McuAudioCodes.EQ, enc.first, enc.second, p.family.name)
    }

    private fun flush() {
        val batch = synchronized(pendingEq) { val c = pendingEq.toList(); pendingEq.clear(); c }
        val p = profile ?: return
        batch.sortedBy { p.writeOrder(it.first) }.forEach { (s, v) -> sendEq(s, v) }
    }

    private fun raw2(what: Int, a1: Int, why: String) {
        val inst = tw ?: return
        runCatching {
            Log.i(TAG, "write($what,$a1) [$why]")
            write2?.invoke(inst, what, a1)
        }.onFailure { Log.w(TAG, "write($what,$a1) falhou: ${it.message}") }
    }

    private fun raw3(what: Int, a1: Int, a2: Int, why: String) {
        val inst = tw ?: return
        runCatching {
            Log.i(TAG, "write($what,$a1,$a2) [$why]")
            write3?.invoke(inst, what, a1, a2)
        }.onFailure { Log.w(TAG, "write($what,$a1,$a2) falhou: ${it.message}") }
    }

    private fun onMessage(msg: Message) {
        try {
            when (msg.what) {
                MSG_FLUSH -> flush()
                McuAudioCodes.MCU_INFO -> if (msg.arg1 == 0) {
                    val version = msg.obj as? String ?: return
                    val code = McuAudioDecoder.chipCodeFromVersion(version)
                    val family = AudioChipFamily.fromCode(code)
                    profile = ChipProfile.forFamily(family)
                    Log.i(TAG, "MCU '$version' -> chip $code ($family)")
                    listener.onChipDetected(code, family, version)
                }
                McuAudioCodes.EQ -> {
                    val bytes = msg.obj as? ByteArray ?: return
                    val snap = McuAudioSnapshot.fromBytes(bytes)
                    Log.d(TAG, "estado EQ (${bytes.size} bytes): ${snap.toMap().values.take(56).joinToString(",")}")
                    listener.onEqSnapshot(snap)
                }
                McuAudioCodes.VOLUME -> listener.onVolume(McuAudioDecoder.decodeVolume(msg.arg1, msg.arg2))
                McuAudioCodes.CALL_STATE -> listener.onCallState(msg.arg1 != 0)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "evento ${msg.what} inválido: ${t.message}")
        }
    }
}
