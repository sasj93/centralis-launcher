package com.centralis.launcher.core.bt

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.os.Build
import android.os.IBinder
import android.os.Parcel
import android.os.SystemClock
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

enum class BtCallState {
    IDLE, INCOMING, ACTIVE, OUTGOING;

    companion object {
        /** Topway `com.tw.bt` call state: 0 idle, 1 ringing, 2 talking, 3/4 dialing/alerting. */
        fun fromTopway(code: Int): BtCallState = when (code) {
            1 -> INCOMING
            2 -> ACTIVE
            3, 4 -> OUTGOING
            else -> IDLE
        }
    }
}

data class BtPhoneState(
    val serviceAvailable: Boolean = false,
    val connected: Boolean = false,
    val phoneName: String = "",
    val phoneMac: String = "",
    /** 0..5 bars, -1 unknown. */
    val signalBars: Int = -1,
    /** 0..5 bars, -1 unknown. */
    val batteryBars: Int = -1,
    val callState: BtCallState = BtCallState.IDLE,
    val callName: String = "",
    val callNumber: String = "",
    /** elapsedRealtime when the call became ACTIVE, 0 otherwise. */
    val callActiveSinceMs: Long = 0L,
    val micMuted: Boolean = false,
    val trackTitle: String = "",
    val trackArtist: String = "",
    val trackPositionMs: Long = 0L,
    val trackDurationMs: Long = 0L,
    val headUnitBtName: String = "",
    val headUnitBtPin: String = "",
    val recentCalls: List<RecentCall> = emptyList()
) {
    val hasCall: Boolean get() = callState != BtCallState.IDLE
    val callerLabel: String get() = callName.ifBlank { callNumber.ifBlank { "Número privado" } }
    val hasTrack: Boolean get() = trackTitle.isNotBlank()
}

data class RecentCall(val label: String, val number: String, val incoming: Boolean, val atMillis: Long)

/**
 * Bluetooth phone integration for Topway T100 head units.
 *
 * The Bluetooth chip (AIC8800 + `gocsdk`) is owned by the factory app `com.tw.bt` (system uid).
 * Instead of competing for it, Centralis talks to that app through the public channels it already
 * exposes for voice assistants (Unisound / AISpeech / EasyConn) — reverse-engineered from the APK:
 *
 * State (broadcasts sent by com.tw.bt):
 *  - `com.android.bt.connected` / `com.android.bt.disconnected`
 *  - `net.easyconn.bt.connected` / `net.easyconn.bt.closed` (+ `name`, `mac` String[])
 *  - `com.unisound.intent.action.SEND_PAIR_INFO` (`pairName`, `pairMac`)
 *  - `com.tw.bt_phone_info` (`singal`, `power`)
 *  - `com.unisound.intent.action.SEND_CALL_INFO` (`state`, `callName`, `callNumber`)
 *  - `com.unisound.intent.action.SEND_ID3_INFO` (`musicTitle`, `musicArtist`, `musicProgress`, `musicDuration`)
 *  - `com.unisound.intent.action.SEND_DEVICE_INFO` (`deviceName`, `devicePin`)
 *
 * Commands:
 *  - broadcasts `action.intent.AIOS_ACCEPT|AIOS_REJECT|AIOS_DIAL(number)|AIOS_SWITCH_VOICE|AIOS_MUTE_VOICE`
 *  - BT music via the exported `com.tw.service.xt/.CommandService` binder (ITWCommandAidl).
 */
@Singleton
class TopwayBtBridge @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val TAG = "TopwayBtBridge"
        const val BT_PACKAGE = "com.tw.bt"
        private const val XT_PACKAGE = "com.tw.service.xt"
        private const val XT_BIND_ACTION = "com.tw.service.xt.CommandService.Bind"
        private const val XT_DESCRIPTOR = "com.tw.service.xt.aidl.ITWCommandAidl"
        private const val TX_BT_OPEN_MUSIC = 22
        private const val TX_BT_PLAY_MUSIC = 23
        private const val TX_BT_PRE = 24
        private const val TX_BT_NEXT = 25

        const val ACTION_CONNECTED = "com.android.bt.connected"
        const val ACTION_DISCONNECTED = "com.android.bt.disconnected"
        const val ACTION_EC_CONNECTED = "net.easyconn.bt.connected"
        const val ACTION_EC_CLOSED = "net.easyconn.bt.closed"
        const val ACTION_PAIR_INFO = "com.unisound.intent.action.SEND_PAIR_INFO"
        const val ACTION_PHONE_INFO = "com.tw.bt_phone_info"
        const val ACTION_CALL_INFO = "com.unisound.intent.action.SEND_CALL_INFO"
        const val ACTION_ID3_INFO = "com.unisound.intent.action.SEND_ID3_INFO"
        const val ACTION_DEVICE_INFO = "com.unisound.intent.action.SEND_DEVICE_INFO"

        /**
         * Topway reports signal/battery either as 0..5 bars or as a percentage depending on the
         * phone; normalise both to 0..5 bars.
         */
        fun normalizeBars(raw: Int): Int = when {
            raw < 0 -> -1
            raw <= 5 -> raw
            raw <= 100 -> ((raw + 10) / 20).coerceIn(0, 5)
            else -> -1
        }

        /** ID3 progress/duration come in ms from most phones but seconds from some; normalise to ms. */
        fun normalizeMs(raw: Int): Long = when {
            raw <= 0 -> 0L
            raw < 20_000 -> raw * 1000L
            else -> raw.toLong()
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = context.getSharedPreferences("centralis_bt_recents", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(BtPhoneState(recentCalls = loadRecents()))
    val state: StateFlow<BtPhoneState> = _state.asStateFlow()

    @Volatile private var started = false
    @Volatile private var xtBinder: IBinder? = null
    private var pollJob: Job? = null

    private val xtConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            xtBinder = service
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            xtBinder = null
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            intent ?: return
            handleIntent(intent)
        }
    }

    fun start() {
        if (started) return
        started = true

        val installed = runCatching { context.packageManager.getPackageInfo(BT_PACKAGE, 0) }.isSuccess
        _state.update { it.copy(serviceAvailable = installed) }
        if (!installed) return

        val filter = IntentFilter().apply {
            listOf(
                ACTION_CONNECTED, ACTION_DISCONNECTED, ACTION_EC_CONNECTED, ACTION_EC_CLOSED,
                ACTION_PAIR_INFO, ACTION_PHONE_INFO, ACTION_CALL_INFO, ACTION_ID3_INFO, ACTION_DEVICE_INFO
            ).forEach(::addAction)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                context.registerReceiver(receiver, filter)
            }
        }.onFailure { Log.w(TAG, "registerReceiver failed", it) }

        bindXtService()
        requestFullStatus()

        // Battery / signal / ID3 are only pushed on some changes; refresh periodically while connected.
        pollJob = scope.launch {
            while (isActive) {
                delay(if (_state.value.connected) 15_000L else 30_000L)
                if (_state.value.connected) {
                    sendQuery("com.unisound.intent.action.GET_BATTARY_INFO")
                    sendQuery("com.unisound.intent.action.GET_ID3_INFO")
                } else {
                    sendQuery("net.easyconn.bt.checkstatus")
                }
            }
        }
    }

    fun requestFullStatus() {
        sendQuery("net.easyconn.bt.checkstatus")
        sendQuery("com.unisound.intent.action.GET_PAIR_INFO")
        sendQuery("com.unisound.intent.action.GET_CALL_INFO")
        sendQuery("com.unisound.intent.action.GET_BATTARY_INFO")
        // GET_ID3_INFO also enables continuous ID3 broadcasts inside com.tw.bt.
        sendQuery("com.unisound.intent.action.GET_ID3_INFO")
        sendQuery("com.unisound.intent.action.GET_DEVICE_INFO")
    }

    // ---------------------------------------------------------------- commands

    fun answer() = sendCommand("action.intent.AIOS_ACCEPT")

    fun hangUpOrReject() = sendCommand("action.intent.AIOS_REJECT")

    fun dial(number: String) {
        val clean = number.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        if (clean.isBlank()) return
        sendCommand("action.intent.AIOS_DIAL") { putExtra("number", clean) }
        rememberCall("", clean, incoming = false)
        _state.update { it.copy(callState = BtCallState.OUTGOING, callNumber = clean, callName = "") }
    }

    /** Moves call audio between the car speakers and the phone handset. */
    fun switchVoiceToPhone() = sendCommand("action.intent.AIOS_SWITCH_VOICE")

    fun toggleMicMute() {
        sendCommand("action.intent.AIOS_MUTE_VOICE")
        _state.update { it.copy(micMuted = !it.micMuted) }
    }

    fun musicPlayPause() = transactXt(TX_BT_PLAY_MUSIC)
    fun musicNext() = transactXt(TX_BT_NEXT)
    fun musicPrevious() = transactXt(TX_BT_PRE)
    fun openBtMusicSource() = transactXt(TX_BT_OPEN_MUSIC)

    // ---------------------------------------------------------------- internals

    private fun handleIntent(intent: Intent) {
        when (intent.action) {
            ACTION_CONNECTED -> {
                _state.update { it.copy(connected = true) }
                requestFullStatus()
            }
            ACTION_DISCONNECTED -> _state.update {
                it.copy(
                    connected = false, signalBars = -1, batteryBars = -1,
                    callState = BtCallState.IDLE, callActiveSinceMs = 0L, micMuted = false,
                    trackTitle = "", trackArtist = "", trackPositionMs = 0L, trackDurationMs = 0L
                )
            }
            ACTION_EC_CONNECTED -> {
                val name = intent.stringOrFirst("name")
                val mac = intent.stringOrFirst("mac")
                _state.update {
                    it.copy(
                        connected = true,
                        phoneName = name.ifBlank { it.phoneName },
                        phoneMac = mac.ifBlank { it.phoneMac }
                    )
                }
            }
            ACTION_EC_CLOSED -> _state.update { it.copy(connected = false) }
            ACTION_PAIR_INFO -> {
                val name = intent.getStringExtra("pairName").orEmpty()
                val mac = intent.getStringExtra("pairMac").orEmpty()
                if (name.isNotBlank() || mac.isNotBlank()) {
                    _state.update { it.copy(phoneName = name.ifBlank { it.phoneName }, phoneMac = mac.ifBlank { it.phoneMac }) }
                }
            }
            ACTION_PHONE_INFO -> {
                val sig = normalizeBars(intent.getIntExtra("singal", -1))
                val bat = normalizeBars(intent.getIntExtra("power", -1))
                _state.update { it.copy(signalBars = sig, batteryBars = bat) }
            }
            ACTION_CALL_INFO -> {
                val newState = BtCallState.fromTopway(intent.getIntExtra("state", 0))
                val name = intent.getStringExtra("callName").orEmpty()
                val number = intent.getStringExtra("callNumber").orEmpty()
                val prev = _state.value
                if (newState != BtCallState.IDLE && prev.callState == BtCallState.IDLE && number.isNotBlank()) {
                    rememberCall(name, number, incoming = newState == BtCallState.INCOMING)
                }
                _state.update { cur ->
                    val activeSince = when {
                        newState == BtCallState.ACTIVE && cur.callState != BtCallState.ACTIVE -> SystemClock.elapsedRealtime()
                        newState == BtCallState.ACTIVE -> cur.callActiveSinceMs
                        else -> 0L
                    }
                    cur.copy(
                        connected = if (newState != BtCallState.IDLE) true else cur.connected,
                        callState = newState,
                        callName = if (newState == BtCallState.IDLE) "" else name.ifBlank { cur.callName },
                        callNumber = if (newState == BtCallState.IDLE) "" else number.ifBlank { cur.callNumber },
                        callActiveSinceMs = activeSince,
                        micMuted = if (newState == BtCallState.IDLE) false else cur.micMuted
                    )
                }
            }
            ACTION_ID3_INFO -> {
                val title = intent.getStringExtra("musicTitle").orEmpty().trim()
                val artist = intent.getStringExtra("musicArtist").orEmpty().trim()
                _state.update {
                    it.copy(
                        trackTitle = title,
                        trackArtist = artist,
                        trackPositionMs = normalizeMs(intent.getIntExtra("musicProgress", 0)),
                        trackDurationMs = normalizeMs(intent.getIntExtra("musicDuration", 0))
                    )
                }
            }
            ACTION_DEVICE_INFO -> _state.update {
                it.copy(
                    headUnitBtName = intent.getStringExtra("deviceName").orEmpty(),
                    headUnitBtPin = intent.getStringExtra("devicePin").orEmpty()
                )
            }
        }
    }

    private fun rememberCall(name: String, number: String, incoming: Boolean) {
        val entry = RecentCall(name, number, incoming, System.currentTimeMillis())
        val next = (listOf(entry) + _state.value.recentCalls.filterNot { it.number == number }).take(8)
        _state.update { it.copy(recentCalls = next) }
        runCatching {
            prefs.edit().putString(
                "recents",
                next.joinToString("\n") { listOf(it.label.replace('|', ' '), it.number, if (it.incoming) "1" else "0", it.atMillis.toString()).joinToString("|") }
            ).apply()
        }
    }

    private fun loadRecents(): List<RecentCall> = runCatching {
        prefs.getString("recents", "").orEmpty().lines().mapNotNull { line ->
            val p = line.split('|')
            if (p.size < 4 || p[1].isBlank()) null
            else RecentCall(p[0], p[1], p[2] == "1", p[3].toLongOrNull() ?: 0L)
        }
    }.getOrDefault(emptyList())

    private fun Intent.stringOrFirst(key: String): String =
        getStringExtra(key) ?: getStringArrayExtra(key)?.firstOrNull().orEmpty()

    private fun sendQuery(action: String) {
        runCatching { context.sendBroadcast(Intent(action)) }
    }

    private fun sendCommand(action: String, extras: Intent.() -> Unit = {}) {
        runCatching {
            context.sendBroadcast(Intent(action).setPackage(BT_PACKAGE).apply(extras))
        }.onFailure { Log.w(TAG, "command $action failed", it) }
    }

    private fun bindXtService() {
        runCatching {
            val intent = Intent(XT_BIND_ACTION).setPackage(XT_PACKAGE)
            context.bindService(intent, xtConnection, Context.BIND_AUTO_CREATE)
        }.onFailure { Log.w(TAG, "bind XT failed", it) }
    }

    private fun transactXt(code: Int) {
        val binder = xtBinder
        if (binder == null) {
            bindXtService()
            return
        }
        scope.launch(Dispatchers.IO) {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(XT_DESCRIPTOR)
                binder.transact(code, data, reply, 0)
                reply.readException()
            } catch (t: Throwable) {
                Log.w(TAG, "XT transact $code failed", t)
                xtBinder = null
            } finally {
                data.recycle()
                reply.recycle()
            }
        }
    }
}
