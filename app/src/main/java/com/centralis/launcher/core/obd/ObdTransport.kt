package com.centralis.launcher.core.obd

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

interface ObdTransport {
    val name: String
    fun connect()
    fun sendCommand(command: String, timeoutMs: Long = 1200L): String
    fun isConnected(): Boolean
    fun close()
}

/**
 * Wi-Fi TCP transport for ELM327 WF02H4-OBD2 (default 192.168.0.10:35000 or 192.168.4.1:35000).
 * Explicitly binds sockets to the active Wi-Fi Network so Android 10-15 does not route
 * local adapter IPs over cellular data when the OBD hotspot has no internet.
 */
class WifiObdTransport(
    private val context: Context,
    private val host: String,
    private val port: Int
) : ObdTransport {

    override val name: String = "Wi-Fi $host:$port"
    private val commandLock = ReentrantLock()
    private var socket: Socket? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null

    override fun connect() {
        close()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val wifiNetwork = findActiveWifiNetwork(cm)

        val sock = runCatching {
            wifiNetwork?.socketFactory?.createSocket() ?: Socket()
        }.getOrElse { Socket() }

        sock.tcpNoDelay = true
        sock.soTimeout = 1500
        sock.connect(InetSocketAddress(host, port), 3500)

        socket = sock
        input = sock.getInputStream()
        output = sock.getOutputStream()
    }

    // Round-trip statistics, logged every 40 requests (tuning the real-time rate in the car).
    private var statN = 0
    private var statSum = 0L
    private var statMax = 0L
    private var statMin = Long.MAX_VALUE
    private var statTimeouts = 0

    private fun recordLatency(ms: Long, timedOut: Boolean) {
        statN++; statSum += ms
        if (ms > statMax) statMax = ms
        if (ms < statMin) statMin = ms
        if (timedOut) statTimeouts++
        if (statN >= 40) {
            Log.i("CentralisObd", "OBD_LATENCY -> media ${statSum / statN} ms, min $statMin, max $statMax, timeouts $statTimeouts/40")
            statN = 0; statSum = 0; statMax = 0; statMin = Long.MAX_VALUE; statTimeouts = 0
        }
    }

    override fun sendCommand(command: String, timeoutMs: Long): String = commandLock.withLock {
        val t0 = android.os.SystemClock.elapsedRealtime()
        val out = sendCommandInner(command, timeoutMs)
        recordLatency(android.os.SystemClock.elapsedRealtime() - t0, out.isBlank())
        out
    }

    private fun sendCommandInner(command: String, timeoutMs: Long): String {
        val out = output ?: error("Wi-Fi OBD desconectado")
        val inp = input ?: error("Wi-Fi OBD desconectado")
        return writeAndReadUntilPrompt(out, inp, command, timeoutMs)
    }

    override fun isConnected(): Boolean = socket?.let { it.isConnected && !it.isClosed } == true

    override fun close() {
        runCatching { input?.close() }
        runCatching { output?.close() }
        runCatching { socket?.close() }
        input = null
        output = null
        socket = null
    }

    @Suppress("DEPRECATION")
    private fun findActiveWifiNetwork(cm: ConnectivityManager?): Network? {
        if (cm == null) return null
        for (net in cm.allNetworks) {
            val caps = cm.getNetworkCapabilities(net) ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                return net
            }
        }
        return null
    }
}

/**
 * Classic Bluetooth SPP transport with insecure RFCOMM fallback for head units.
 */
@SuppressLint("MissingPermission")
class ClassicBtObdTransport(
    private val adapter: BluetoothAdapter,
    private val macAddress: String
) : ObdTransport {

    companion object {
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }

    override val name: String = "BT Clássico ($macAddress)"
    private val commandLock = ReentrantLock()
    private var socket: BluetoothSocket? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null

    override fun connect() {
        close()
        runCatching { adapter.cancelDiscovery() }
        val device: BluetoothDevice = adapter.getRemoteDevice(macAddress)
        val btSocket = runCatching {
            device.createRfcommSocketToServiceRecord(SPP_UUID).apply { connect() }
        }.recoverCatching {
            device.createInsecureRfcommSocketToServiceRecord(SPP_UUID).apply { connect() }
        }.getOrElse {
            @Suppress("DiscouragedPrivateApi")
            val m = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
            (m.invoke(device, 1) as BluetoothSocket).apply { connect() }
        }
        socket = btSocket
        input = btSocket.inputStream
        output = btSocket.outputStream
    }

    override fun sendCommand(command: String, timeoutMs: Long): String = commandLock.withLock {
        val out = output ?: error("Bluetooth OBD desconectado")
        val inp = input ?: error("Bluetooth OBD desconectado")
        return@withLock writeAndReadUntilPrompt(out, inp, command, timeoutMs)
    }

    override fun isConnected(): Boolean = socket?.isConnected == true

    override fun close() {
        runCatching { input?.close() }
        runCatching { output?.close() }
        runCatching { socket?.close() }
        input = null
        output = null
        socket = null
    }
}

/**
 * Bluetooth 4.0 Low Energy (BLE) GATT Serial Transport for V02H4 / WF02H4 / Carista / Veepeak / Vgate adapters.
 * Auto-probes FFF0 (FFF1/FFF2), FFE0 (FFE1/FFE2 or dual FFE1), 18F0 (2AF0/2AF1), Nordic UART, and generic Notify+Write.
 */
@SuppressLint("MissingPermission")
class BleObdTransport(
    private val context: Context,
    private val adapter: BluetoothAdapter,
    private val macAddress: String
) : ObdTransport {

    companion object {
        private const val TAG = "CentralisObd"
        private val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        private val PROFILE_CANDIDATES = listOf(
            // V02H4 / WF02H4 / Veepeak primary UART profile
            Triple(
                UUID.fromString("0000fff0-0000-1000-8000-00805f9b34fb"),
                UUID.fromString("0000fff1-0000-1000-8000-00805f9b34fb"),
                UUID.fromString("0000fff2-0000-1000-8000-00805f9b34fb")
            ),
            // Vgate / HM-10 FFE0 profile
            Triple(
                UUID.fromString("0000ffe0-0000-1000-8000-00805f9b34fb"),
                UUID.fromString("0000ffe1-0000-1000-8000-00805f9b34fb"),
                UUID.fromString("0000ffe2-0000-1000-8000-00805f9b34fb")
            ),
            // Dual-role FFE1
            Triple(
                UUID.fromString("0000ffe0-0000-1000-8000-00805f9b34fb"),
                UUID.fromString("0000ffe1-0000-1000-8000-00805f9b34fb"),
                UUID.fromString("0000ffe1-0000-1000-8000-00805f9b34fb")
            ),
            // 18F0 secure stack
            Triple(
                UUID.fromString("000018f0-0000-1000-8000-00805f9b34fb"),
                UUID.fromString("00002af0-0000-1000-8000-00805f9b34fb"),
                UUID.fromString("00002af1-0000-1000-8000-00805f9b34fb")
            ),
            // Nordic UART Service (NUS)
            Triple(
                UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e"),
                UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e"),
                UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
            )
        )
    }

    override val name: String = "BLE ($macAddress)"

    private var gatt: BluetoothGatt? = null
    private var rxChar: BluetoothGattCharacteristic? = null
    private var txChar: BluetoothGattCharacteristic? = null
    @Volatile private var connected = false
    @Volatile private var maxPayloadBytes = 20

    private val commandLock = ReentrantLock()
    private val bufferLock = ReentrantLock()
    private val rxBuffer = StringBuilder()
    @Volatile private var pendingReadyDeferred: CompletableDeferred<Unit>? = null
    @Volatile private var pendingPromptDeferred: CompletableDeferred<String>? = null
    @Volatile private var pendingWriteDeferred: CompletableDeferred<Boolean>? = null

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            Log.i(TAG, "BLE onConnectionStateChange addr=$macAddress status=$status newState=$newState")
            if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
                connected = false
                pendingReadyDeferred?.completeExceptionally(IllegalStateException("BLE desconectado (status $status)"))
                pendingPromptDeferred?.completeExceptionally(IllegalStateException("BLE desconectado"))
                return
            }
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                // Android BLE: discovering right inside the connect callback sometimes never answers
                // (seen on the Topway A133 with the real scanner). Give the stack ~600 ms first.
                discoveryHandler.postDelayed({ startDiscovery(g, attempt = 1) }, 600L)
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            // Keep writes capped at 20 bytes for maximum compatibility with V02H4/WF02H4 ELM327 v1.5 clones
            maxPayloadBytes = 20
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            servicesDiscovered = true
            Log.i(TAG, "BLE onServicesDiscovered status=$status serviceCount=${g.services.size}")
            if (status != BluetoothGatt.GATT_SUCCESS) {
                pendingReadyDeferred?.completeExceptionally(IllegalStateException("Falha GATT ($status)"))
                return
            }
            for (svc in g.services) {
                Log.i(TAG, "BLE service: ${svc.uuid}")
                for (ch in svc.characteristics) {
                    Log.i(TAG, "  char: ${ch.uuid} props=0x${Integer.toHexString(ch.properties)}")
                }
            }
            val pair = resolveCharacteristics(g)
            if (pair == null) {
                pendingReadyDeferred?.completeExceptionally(IllegalStateException("Perfil serial BLE (FFF0/FFE0) não encontrado"))
                return
            }
            rxChar = pair.first
            txChar = pair.second
            // Default BLE connection interval is long (and shared with the phone's audio on this
            // head unit): every ELM request waited several radio intervals. Ask for the short one.
            val prio = runCatching { g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH) }.getOrDefault(false)
            Log.i(TAG, "BLE connection priority HIGH requested=$prio")
            Log.i(TAG, "BLE selected rx=${pair.first.uuid} tx=${pair.second.uuid}")

            g.setCharacteristicNotification(pair.first, true)
            val desc = pair.first.getDescriptor(CCCD_UUID)
            if (desc != null) {
                val cccdValue = if ((pair.first.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) {
                    BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                } else {
                    BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    g.writeDescriptor(desc, cccdValue)
                } else {
                    @Suppress("DEPRECATION")
                    desc.value = cccdValue
                    @Suppress("DEPRECATION")
                    g.writeDescriptor(desc)
                }
            } else {
                Log.i(TAG, "BLE no CCCD descriptor on rxChar; marking connected")
                connected = true
                pendingReadyDeferred?.complete(Unit)
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            Log.i(TAG, "BLE onDescriptorWrite uuid=${descriptor.uuid} status=$status")
            connected = true
            pendingReadyDeferred?.complete(Unit)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            pendingWriteDeferred?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            val bytes = characteristic.value ?: return
            handleIncomingBytes(bytes)
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            handleIncomingBytes(value)
        }
    }

    private val discoveryHandler = android.os.Handler(android.os.Looper.getMainLooper())
    @Volatile private var servicesDiscovered = false

    /** Starts service discovery; if no answer in 5 s, clears the GATT cache and tries once more. */
    private fun startDiscovery(g: BluetoothGatt, attempt: Int) {
        if (gatt !== g || servicesDiscovered) return
        val started = g.discoverServices()
        Log.i(TAG, "BLE discoverServices attempt=$attempt initiated=$started")
        if (attempt < 2) {
            discoveryHandler.postDelayed({
                if (gatt === g && !servicesDiscovered) {
                    Log.w(TAG, "BLE discovery sem resposta; limpando cache GATT e repetindo")
                    runCatching { g.javaClass.getMethod("refresh").invoke(g) }
                    startDiscovery(g, attempt + 1)
                }
            }, 5_000L)
        }
    }

    private fun handleIncomingBytes(bytes: ByteArray) {
        val text = String(bytes, Charsets.US_ASCII)
        bufferLock.withLock {
            rxBuffer.append(text)
            if (rxBuffer.contains(">")) {
                val out = rxBuffer.toString()
                rxBuffer.clear()
                pendingPromptDeferred?.complete(out)
            }
        }
    }

    override fun connect() {
        close()
        Log.i(TAG, "BLE connectGatt addr=$macAddress TRANSPORT_LE")
        val device = adapter.getRemoteDevice(macAddress)
        val ready = CompletableDeferred<Unit>()
        pendingReadyDeferred = ready
        servicesDiscovered = false
        gatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)

        // withTimeout would throw a CancellationException, which the session loop treats as
        // "job cancelled" and silently stops reconnecting. Report a plain failure instead.
        val outcome: Result<Unit>? = kotlinx.coroutines.runBlocking {
            withTimeoutOrNull(16_000L) { runCatching { ready.await() } }
        }
        if (outcome == null) {
            close()
            throw IllegalStateException("BLE: scanner não respondeu à descoberta de serviços")
        }
        outcome.exceptionOrNull()?.let {
            close()
            throw IllegalStateException(it.message ?: "Falha BLE")
        }
    }

    private var statN = 0
    private var statSum = 0L
    private var statMax = 0L
    private var statMin = Long.MAX_VALUE
    private var statTimeouts = 0

    private fun recordLatency(ms: Long, timedOut: Boolean) {
        statN++; statSum += ms
        if (ms > statMax) statMax = ms
        if (ms < statMin) statMin = ms
        if (timedOut) statTimeouts++
        if (statN >= 40) {
            Log.i(TAG, "OBD_LATENCY -> media ${statSum / statN} ms, min $statMin, max $statMax, timeouts $statTimeouts/40")
            statN = 0; statSum = 0; statMax = 0; statMin = Long.MAX_VALUE; statTimeouts = 0
        }
    }

    override fun sendCommand(command: String, timeoutMs: Long): String = commandLock.withLock {
        val t0 = android.os.SystemClock.elapsedRealtime()
        val res = sendBle(command, timeoutMs)
        recordLatency(android.os.SystemClock.elapsedRealtime() - t0, res.isBlank())
        res
    }

    private fun sendBle(command: String, timeoutMs: Long): String {
        val g = gatt ?: error("BLE desconectado")
        val tx = txChar ?: error("Característica TX BLE ausente")
        if (!connected) error("BLE desconectado")

        bufferLock.withLock { rxBuffer.clear() }
        val promptDef = CompletableDeferred<String>()
        pendingPromptDeferred = promptDef

        val payload = "$command\r".toByteArray(Charsets.US_ASCII)
        val writeType = if ((tx.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        }

        var offset = 0
        while (offset < payload.size) {
            val end = minOf(offset + maxPayloadBytes, payload.size)
            val chunk = payload.copyOfRange(offset, end)
            val writeDef = CompletableDeferred<Boolean>()
            pendingWriteDeferred = writeDef
            // The Android GATT queue holds one operation: "false" means the previous write (or a
            // notification) is still in flight. Retry briefly instead of losing the command.
            var initiated = false
            for (attempt in 0 until 5) {
                initiated = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    g.writeCharacteristic(tx, chunk, writeType) == android.bluetooth.BluetoothStatusCodes.SUCCESS
                } else {
                    @Suppress("DEPRECATION")
                    tx.writeType = writeType
                    @Suppress("DEPRECATION")
                    tx.value = chunk
                    @Suppress("DEPRECATION")
                    g.writeCharacteristic(tx)
                }
                if (initiated) break
                Thread.sleep(20L + attempt * 20L)
            }
            if (!initiated) {
                Log.w(TAG, "BLE writeCharacteristic($command) recusado 5x")
            }
            if (writeType == BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) {
                val acked = kotlinx.coroutines.runBlocking { withTimeoutOrNull(1000L) { writeDef.await() } }
                if (acked == null) Log.w(TAG, "BLE write sem confirmação ($command)")
            } else if (end < payload.size) {
                Thread.sleep(15L)
            }
            offset = end
        }

        return kotlinx.coroutines.runBlocking {
            try {
                withTimeout(timeoutMs) { promptDef.await() }
            } catch (_: Exception) {
                bufferLock.withLock {
                    val partial = rxBuffer.toString()
                    rxBuffer.clear()
                    if (partial.isBlank()) {
                        Log.w(TAG, "BLE sendCommand($command) timeout=${timeoutMs}ms with empty reply")
                    }
                    partial
                }
            }
        }
    }

    override fun isConnected(): Boolean = connected && gatt != null

    override fun close() {
        connected = false
        discoveryHandler.removeCallbacksAndMessages(null)
        pendingReadyDeferred?.cancel()
        pendingPromptDeferred?.cancel()
        pendingWriteDeferred?.cancel()
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
        gatt = null
        rxChar = null
        txChar = null
    }

    private fun resolveCharacteristics(g: BluetoothGatt): Pair<BluetoothGattCharacteristic, BluetoothGattCharacteristic>? {
        for ((svcUuid, rxUuid, txUuid) in PROFILE_CANDIDATES) {
            val svc = g.getService(svcUuid) ?: continue
            val rx = svc.getCharacteristic(rxUuid)
            val tx = svc.getCharacteristic(txUuid)
            if (rx != null && tx != null) {
                return rx to tx
            }
        }
        // Generic fallback across discovered services
        for (svc in g.services) {
            val notifyChar = svc.characteristics.firstOrNull {
                (it.properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE)) != 0
            }
            val writeChar = svc.characteristics.firstOrNull {
                (it.properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)) != 0
            }
            if (notifyChar != null && writeChar != null) {
                return notifyChar to writeChar
            }
        }
        return null
    }
}

private fun writeAndReadUntilPrompt(
    output: OutputStream,
    input: InputStream,
    command: String,
    timeoutMs: Long
): String {
    // Drain any stale bytes before issuing next PID
    while (input.available() > 0) {
        input.read()
    }
    output.write("$command\r".toByteArray(Charsets.US_ASCII))
    output.flush()

    val sb = StringBuilder(64)
    val buf = ByteArray(256)
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
        val avail = input.available()
        if (avail > 0) {
            val read = input.read(buf, 0, minOf(avail, buf.size))
            if (read <= 0) break
            val chunk = String(buf, 0, read, Charsets.US_ASCII)
            sb.append(chunk)
            if (chunk.contains(">")) break
        } else {
            Thread.sleep(15L)
        }
    }
    return sb.toString()
}
