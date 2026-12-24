package com.centralis.launcher.core.obd

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import android.os.SystemClock
import android.util.Log
import com.centralis.launcher.core.prefs.CentralisPreferences
import com.centralis.launcher.core.prefs.CentralisSettings
import com.centralis.launcher.core.prefs.FuelType
import com.centralis.launcher.core.prefs.ObdTransportType
import com.centralis.launcher.core.telemetry.TelemetryEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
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
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sin

enum class ObdConnectionStatus(val label: String) {
    DISCONNECTED("Desconectado"),
    CONNECTING("Conectando..."),
    CONNECTED("Conectado (ELM327)"),
    SIMULATING("Modo Simulação"),
    ERROR("Erro de Conexão")
}

data class ObdDeviceInfo(
    val name: String,
    val address: String,
    val rssi: Int = 0,
    val isBle: Boolean = false
)

/** Misfire counters of one cylinder from OBD Mode 06 (MID A2..A5 on a 4-cylinder engine). */
data class CylinderMisfire(
    val cylinder: Int,
    /** TID 0C: misfires counted in the current/last driving cycle. */
    val currentCycle: Int?,
    /** TID 0B: exponentially weighted average over the last 10 driving cycles. */
    val average10Cycles: Int?
)

data class ObdState(
    val status: ObdConnectionStatus = ObdConnectionStatus.DISCONNECTED,
    val transportType: ObdTransportType = ObdTransportType.WIFI,
    val deviceName: String = "",
    val adapterFirmware: String = "",
    val protocolName: String = "",
    val obdStandard: String = "",
    val vin: String = "",
    val supportedPidCount: Int = 0,
    val supportedPidHexList: List<String> = emptyList(),

    // Core Engine & Driving PIDs
    val rpm: Int = 0,
    val speedKmh: Int = 0,
    val estimatedGear: String = "--",
    val coolantTempC: Int = 0,
    val intakeAirTempC: Int = 0,
    val oilTempC: Int? = null,
    val catalystTempC: Float? = null,
    val ambientTempC: Int? = null,
    val engineLoadPercent: Int = 0,
    val throttlePercent: Int = 0,
    val timingAdvanceDeg: Float = 0f,
    val mafGramsPerSec: Float? = null,
    val mapKpa: Int? = null,
    val barometricKpa: Int? = null,
    val fuelPressureKpa: Int? = null,
    val stftB1Percent: Float = 0f,
    val ltftB1Percent: Float = 0f,
    val ethanolPercent: Float? = null,
    val fuelSystemStatusLabel: String = "Aguardando",
    val isDecelFuelCut: Boolean = false,
    val fuelSystemHasFault: Boolean = false,
    val o2VoltageB1S1: Float? = null,
    val lambdaEquivRatio: Float? = null,
    val o2VoltageB1S2: Float? = null,
    val batteryVoltage: Float = 0f,
    val ecuVoltage: Float? = null,
    val fuelLevelPercent: Float? = null,
    val runTimeSeconds: Int = 0,
    val distanceWithMilKm: Int = 0,
    val distanceSinceClearKm: Int = 0,
    val milOn: Boolean = false,
    /** null = not read yet; empty = the ECU does not publish Mode 06 misfire monitors. */
    val misfires: List<CylinderMisfire>? = null,

    // Diagnostics & Readiness
    val confirmedDtcs: List<DtcCode> = emptyList(),
    val pendingDtcs: List<DtcCode> = emptyList(),
    val permanentDtcs: List<DtcCode> = emptyList(),
    val freezeFrame: FreezeFrameSnapshot? = null,
    val readinessMonitors: List<ReadinessMonitor> = emptyList(),

    // Consumption & Health
    val fuelMetrics: FuelMetrics = FuelMetrics(),
    val healthReport: VehicleHealthReport = VehicleHealthReport(),

    // Discovery & Console
    val pairedClassicDevices: List<ObdDeviceInfo> = emptyList(),
    val scannedBleDevices: List<ObdDeviceInfo> = emptyList(),
    val isBleScanning: Boolean = false,
    val isScanningDtcs: Boolean = false,
    val lastDtcScanSummary: String = "",
    val wifiSsidHint: String = "",
    val wifiGatewayHint: String = "",
    val simulatedFaultActive: Boolean = false,
    val isCsvLogging: Boolean = false,
    val lastCsvPath: String = "",
    val statusMessage: String = "",
    val protocolConsole: List<String> = emptyList()
) {
    val dtcCodes: List<DtcCode> get() = confirmedDtcs + pendingDtcs + permanentDtcs
}

@Singleton
class Obd2Manager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferences: CentralisPreferences,
    private val telemetryEngine: TelemetryEngine,
    val fuelLedger: FuelLedger,
    val fuelQuality: FuelQualityMonitor,
    val refuelDetector: RefuelDetector
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollingJob: Job? = null
    private var transport: ObdTransport? = null
    private var bleScanStopJob: Job? = null
    private var activeBleCallback: ScanCallback? = null

    private val _state = MutableStateFlow(ObdState())
    /** Full-rate state for logic (analysis, consumption, alerts). */
    val state: StateFlow<ObdState> = _state.asStateFlow()

    /** Same state for screens, at most 4 updates/s: temperatures and trims don't need more, and
     *  every update recomposes the cards that show them. Gauges use [liveRpm] instead. */
    private val _uiState = MutableStateFlow(ObdState())
    val uiState: StateFlow<ObdState> = _uiState.asStateFlow()

    /** RPM at the full polling rate, for the tachometer (read in the draw phase). */
    private val _liveRpm = MutableStateFlow(0)
    val liveRpm: StateFlow<Int> = _liveRpm.asStateFlow()

    init {
        scope.launch {
            while (true) {
                val v = _state.value
                if (v !== _uiState.value) _uiState.value = v
                if (v.status == ObdConnectionStatus.SIMULATING) _liveRpm.value = v.rpm
                delay(250)
            }
        }
    }

    @Volatile private var fuelType: FuelType = FuelType.GASOLINE
    @Volatile private var engineDispL: Float = 1.339f
    @Volatile private var tankCapacityL: Float = 47f
    @Volatile private var fuelPriceBrl: Float = 6.19f
    @Volatile private var preferredProtocolCode: String = "0"

    @Volatile private var tripLitersAccumulated = 0.0
    @Volatile private var tripKmAccumulated = 0.0

    // The long average (trip computer style): survives restarts, zeroed only by the driver.
    private val avgPrefs by lazy { context.getSharedPreferences("fuel_average", Context.MODE_PRIVATE) }
    @Volatile private var longAverage: ConsumptionAverage? = null
    private var longAverageSavedAtMs = 0L
    private var longAverageSavedKm = -1.0

    private fun longAvg(): ConsumptionAverage = longAverage ?: ConsumptionAverage(
        liters = java.lang.Double.longBitsToDouble(avgPrefs.getLong("liters", 0L)),
        km = java.lang.Double.longBitsToDouble(avgPrefs.getLong("km", 0L)),
        sinceMs = avgPrefs.getLong("since", System.currentTimeMillis())
    ).also { longAverage = it; longAverageSavedKm = it.km }

    private fun saveLongAverage(force: Boolean = false) {
        val a = longAverage ?: return
        val now = SystemClock.elapsedRealtime()
        if (!force && (now - longAverageSavedAtMs < 20_000L || a.km == longAverageSavedKm)) return
        longAverageSavedAtMs = now; longAverageSavedKm = a.km
        avgPrefs.edit().putLong("liters", java.lang.Double.doubleToRawLongBits(a.liters))
            .putLong("km", java.lang.Double.doubleToRawLongBits(a.km)).putLong("since", a.sinceMs).apply()
    }

    /** Zeroes the long average (the "reset" of a trip computer). */
    fun resetAverageFuel() {
        val fresh = ConsumptionAverage(sinceMs = System.currentTimeMillis())
        longAverage = fresh
        saveLongAverage(force = true)
        _state.update { it.copy(fuelMetrics = it.fuelMetrics.copy(avgKmPerLiter = 0f, avgDistanceKm = 0.0, avgLitersUsed = 0.0, avgSinceMs = fresh.sinceMs)) }
    }
    @Volatile private var smoothedLph = -1f
    @Volatile private var lastMisfireReadMs = 0L
    private var lastDistanceCounterReadMs = 0L
    private var distanceCounterLogged = false
    /** Last DTC scan (elapsedRealtime); the polling loop rescans every [DTC_RESCAN_MS]. */
    @Volatile private var lastDtcScanMs = 0L
    @Volatile private var misfireMids: Set<Int>? = null
    @Volatile private var lastFuelSampleElapsedMs = SystemClock.elapsedRealtime()
    @Volatile private var lastSavedFaultSim = false
    @Volatile private var autoConnectAttempted = false
    @Volatile private var currentSettings: CentralisSettings = CentralisSettings()
    @Volatile private var userStopped = false
    @Volatile private var pausePollingForDiag = false
    private var csvWriter: BufferedWriter? = null

    private val consoleRing = ArrayDeque<String>(40)

    companion object {
        private const val TAG = "CentralisObd"
        private const val DTC_RESCAN_MS = 5 * 60_000L
        private val OBD_NAME_KEYWORDS = listOf(
            "OBD", "ELM", "V02", "WF02", "IOS", "V-LINK", "VGATE", "KONNWEI", "CARISTA", "WYFORT"
        )
    }

    init {
        refreshWifiHint()
        registerWifiAutoConnectReceiver()
        scope.launch {
            preferences.settingsFlow.collect { s ->
                currentSettings = s
                fuelType = s.fuelType
                engineDispL = s.engineDisplacementL
                tankCapacityL = s.tankCapacityLiters
                refuelDetector.setTankLiters(s.tankCapacityLiters)
                fuelPriceBrl = s.fuelPricePerLiter
                preferredProtocolCode = s.obdProtocolCode

                _state.update { it.copy(transportType = s.obdTransportType) }

                if (s.obdSimulationMode && _state.value.status != ObdConnectionStatus.SIMULATING) {
                    startSimulation()
                } else if (!s.obdSimulationMode && _state.value.status == ObdConnectionStatus.SIMULATING) {
                    stop()
                } else if (!s.obdSimulationMode && !autoConnectAttempted && _state.value.status == ObdConnectionStatus.DISCONNECTED) {
                    autoConnectAttempted = true
                    when {
                        s.obdTransportType == ObdTransportType.BLE && s.obdBleAddress.isNotBlank() -> {
                            Log.i(TAG, "Auto-connecting saved BLE adapter ${s.obdBleAddress}")
                            connectBle(s.obdBleAddress)
                        }
                        s.obdTransportType == ObdTransportType.BLUETOOTH_CLASSIC && s.obdLastMac.isNotBlank() -> {
                            Log.i(TAG, "Auto-connecting saved Classic BT adapter ${s.obdLastMac}")
                            connectClassic(s.obdLastMac)
                        }
                        s.obdTransportType == ObdTransportType.WIFI -> {
                            // User requirement: always attempt the scanner at every app launch.
                            val obdNet = looksLikeObdWifiNetwork(s)
                            Log.i(TAG, "Boot auto-connect Wi-Fi OBD (obdNetwork=$obdNet)")
                            connectWifiBoot(s.obdWifiHost, s.obdWifiPort, quiet = !obdNet)
                        }
                    }
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    fun refreshWifiHint() {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val ssid = runCatching { wm?.connectionInfo?.ssid?.replace("\"", "") ?: "" }.getOrDefault("")
        _state.update {
            it.copy(
                wifiSsidHint = if (ssid == "<unknown ssid>") "" else ssid,
                wifiGatewayHint = currentWifiGatewayIp()
            )
        }
    }

    /** Gateway IP of the current Wi-Fi (DHCP). On an ELM327 hotspot the adapter IS the gateway. */
    @Suppress("DEPRECATION")
    private fun currentWifiGatewayIp(): String {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return ""
        val gw = runCatching { wm.dhcpInfo?.gateway ?: 0 }.getOrDefault(0)
        if (gw == 0) return ""
        return String.format(
            Locale.US, "%d.%d.%d.%d",
            gw and 0xff, (gw shr 8) and 0xff, (gw shr 16) and 0xff, (gw shr 24) and 0xff
        )
    }

    /**
     * Host candidates for a Wi-Fi connect attempt, tried in order across retries.
     * "auto"/blank -> DHCP gateway first (the adapter's own AP), then the classic ELM327 IPs.
     * Explicit host -> that host first, gateway as fallback (covers adapters on 192.168.4.1).
     */
    private fun resolveWifiCandidates(host: String): List<String> {
        val gateway = currentWifiGatewayIp()
        return if (host.isBlank() || host.equals("auto", true)) {
            listOfNotNull(gateway.takeIf { it.isNotBlank() }, "192.168.0.10", "192.168.4.1").distinct()
        } else {
            listOfNotNull(host, gateway.takeIf { it.isNotBlank() && it != host }).distinct()
        }
    }

    /** True when the current Wi-Fi looks like the scanner's own hotspot (SSID keyword or gateway match). */
    @Suppress("DEPRECATION")
    private fun looksLikeObdWifiNetwork(s: CentralisSettings): Boolean {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val ssid = runCatching { wm?.connectionInfo?.ssid?.replace("\"", "") ?: "" }.getOrDefault("")
        val gateway = currentWifiGatewayIp()
        val ssidLooksObd = OBD_NAME_KEYWORDS.any { ssid.contains(it, ignoreCase = true) }
        val gatewayIsAdapter = gateway.isNotBlank() && (gateway == s.obdWifiHost || gateway == "192.168.4.1")
        return ssidLooksObd || gatewayIsAdapter
    }

    /** Auto-connect when the head unit joins the scanner's Wi-Fi after boot (no-op on ordinary networks). */
    @Suppress("DEPRECATION")
    private fun registerWifiAutoConnectReceiver() {
        runCatching {
            context.registerReceiver(
                object : BroadcastReceiver() {
                    override fun onReceive(c: Context?, intent: Intent?) {
                        refreshWifiHint()
                        val s = currentSettings
                        val st = _state.value.status
                        if (!s.obdSimulationMode && s.obdTransportType == ObdTransportType.WIFI &&
                            !userStopped &&
                            (st == ObdConnectionStatus.DISCONNECTED || st == ObdConnectionStatus.ERROR) &&
                            looksLikeObdWifiNetwork(s)
                        ) {
                            Log.i(TAG, "Wi-Fi OBD network detected -> auto-connect")
                            connectWifi(s.obdWifiHost, s.obdWifiPort)
                        }
                    }
                },
                IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION)
            )
        }.onFailure { Log.w(TAG, "CONNECTIVITY receiver not registered: ${it.message}") }
    }

    @SuppressLint("MissingPermission")
    fun refreshPairedDevices() {
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter: BluetoothAdapter? = btManager?.adapter
        if (adapter == null) {
            _state.update { it.copy(pairedClassicDevices = emptyList(), statusMessage = "Bluetooth indisponível") }
            return
        }
        val list = runCatching {
            adapter.bondedDevices?.map { dev ->
                ObdDeviceInfo(
                    name = dev.name ?: "Dispositivo BT",
                    address = dev.address,
                    isBle = false
                )
            }?.sortedByDescending { info ->
                OBD_NAME_KEYWORDS.any { info.name.contains(it, ignoreCase = true) }
            } ?: emptyList()
        }.getOrElse { emptyList() }
        _state.update { it.copy(pairedClassicDevices = list) }
    }

    @SuppressLint("MissingPermission")
    fun startBleScan() {
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = btManager?.adapter
        if (adapter != null && !adapter.isEnabled) {
            @Suppress("DEPRECATION")
            runCatching { adapter.enable() }
        }
        val scanner: BluetoothLeScanner? = adapter?.bluetoothLeScanner
        if (adapter == null || scanner == null) {
            Log.w(TAG, "startBleScan failed: adapter=$adapter scanner=$scanner")
            _state.update { it.copy(statusMessage = "Bluetooth BLE indisponível") }
            return
        }
        stopBleScan()
        val foundMap = linkedMapOf<String, ObdDeviceInfo>()
        val loggedAddrs = hashSetOf<String>()
        _state.update { it.copy(isBleScanning = true, scannedBleDevices = emptyList(), statusMessage = "Escaneando BLE (V02H4 / ELM327)...") }

        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val dev = result.device ?: return
                val devName = dev.name ?: result.scanRecord?.deviceName ?: "BLE Desconhecido"
                if (loggedAddrs.add(dev.address)) {
                    Log.i(TAG, "BLE found: $devName [${dev.address}] rssi=${result.rssi}")
                }
                val info = ObdDeviceInfo(devName, dev.address, result.rssi, isBle = true)
                foundMap[dev.address] = info
                val sorted = foundMap.values.sortedByDescending { item ->
                    val obdScore = if (OBD_NAME_KEYWORDS.any { item.name.contains(it, ignoreCase = true) }) 1000 else 0
                    obdScore + item.rssi
                }
                _state.update { it.copy(scannedBleDevices = sorted) }
            }

            override fun onScanFailed(errorCode: Int) {
                Log.w(TAG, "BLE scan callback failed with code=$errorCode")
                _state.update { it.copy(isBleScanning = false, statusMessage = "Falha no scan BLE (código $errorCode)") }
            }
        }
        activeBleCallback = cb

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        val started = runCatching {
            scanner.startScan(null, settings, cb)
            Log.i(TAG, "BLE scan started (LOW_LATENCY)")
        }.recoverCatching { err ->
            Log.w(TAG, "LOW_LATENCY startScan failed (${err.message}), retrying default startScan")
            scanner.startScan(cb)
        }
        started.onFailure { err ->
            Log.w(TAG, "BLE startScan failed completely", err)
            activeBleCallback = null
            _state.update { it.copy(isBleScanning = false, statusMessage = "Erro ao iniciar scan BLE: ${err.message}") }
            return
        }

        bleScanStopJob = scope.launch {
            delay(15_000L)
            stopBleScan()
        }
    }

    @SuppressLint("MissingPermission")
    fun stopBleScan() {
        bleScanStopJob?.cancel()
        bleScanStopJob = null
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val scanner = btManager?.adapter?.bluetoothLeScanner
        activeBleCallback?.let { cb ->
            runCatching { scanner?.stopScan(cb) }
        }
        activeBleCallback = null
        _state.update { it.copy(isBleScanning = false) }
    }

    fun connectWifi(host: String = "auto", port: Int = 35000) {
        val candidates = resolveWifiCandidates(host)
        val attempt = AtomicInteger(0)
        scope.launch {
            preferences.setObdTransportType(ObdTransportType.WIFI)
            preferences.setObdWifiEndpoint(host, port)
            preferences.setObdSimulationMode(false)
        }
        startTransportSession(
            label = if (candidates.size > 1) "WF02H4 Wi-Fi (auto)" else "WF02H4 Wi-Fi (${candidates.first()}:$port)",
            transportType = ObdTransportType.WIFI,
            factory = {
                val h = candidates[attempt.getAndIncrement() % candidates.size]
                logConsole("WIFI_TRY -> $h:$port")
                WifiObdTransport(context, h, port)
            }
        )
    }

    /**
     * Launch auto-connect. On an OBD-looking network: full candidate cycle with retries.
     * On any other network: a single quiet probe — failure returns to DISCONNECTED (no ERROR noise at home).
     */
    private fun connectWifiBoot(host: String, port: Int, quiet: Boolean) {
        val candidates = resolveWifiCandidates(host).let { if (quiet) it.take(1) else it }
        val attempt = AtomicInteger(0)
        scope.launch {
            preferences.setObdTransportType(ObdTransportType.WIFI)
            preferences.setObdSimulationMode(false)
        }
        startTransportSession(
            label = "WF02H4 Wi-Fi (auto)",
            transportType = ObdTransportType.WIFI,
            factory = {
                val h = candidates[attempt.getAndIncrement() % candidates.size]
                logConsole("WIFI_TRY -> $h:$port")
                WifiObdTransport(context, h, port)
            },
            maxRetriesOverride = if (quiet) 0 else 5,
            quietOnFail = quiet
        )
    }

    @SuppressLint("MissingPermission")
    fun connectBle(macAddress: String) {
        stopBleScan()
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = btManager?.adapter
        if (adapter == null || macAddress.isBlank()) {
            _state.update { it.copy(status = ObdConnectionStatus.ERROR, statusMessage = "Adaptador BLE indisponível") }
            return
        }
        if (!adapter.isEnabled) {
            @Suppress("DEPRECATION")
            runCatching { adapter.enable() }
        }
        scope.launch {
            preferences.setObdTransportType(ObdTransportType.BLE)
            preferences.setObdBleAddress(macAddress)
            preferences.setObdSimulationMode(false)
        }
        startTransportSession(
            label = "V02H4 BLE ($macAddress)",
            transportType = ObdTransportType.BLE,
            factory = { BleObdTransport(context, adapter, macAddress) }
        )
    }

    fun connect(macAddress: String) = connectClassic(macAddress)

    fun connectClassic(macAddress: String) {
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = btManager?.adapter
        if (adapter == null || macAddress.isBlank()) {
            _state.update { it.copy(status = ObdConnectionStatus.ERROR, statusMessage = "Bluetooth Clássico indisponível") }
            return
        }
        scope.launch {
            preferences.setObdTransportType(ObdTransportType.BLUETOOTH_CLASSIC)
            preferences.setObdLastMac(macAddress)
            preferences.setObdSimulationMode(false)
        }
        startTransportSession(
            label = "ELM327 BT ($macAddress)",
            transportType = ObdTransportType.BLUETOOTH_CLASSIC,
            factory = { ClassicBtObdTransport(adapter, macAddress) }
        )
    }

    private fun startTransportSession(
        label: String,
        transportType: ObdTransportType,
        factory: () -> ObdTransport,
        maxRetriesOverride: Int? = null,
        quietOnFail: Boolean = false
    ) {
        stop()
        userStopped = false
        _state.update {
            it.copy(
                status = ObdConnectionStatus.CONNECTING,
                transportType = transportType,
                deviceName = label,
                statusMessage = "Conectando via $label..."
            )
        }

        pollingJob = scope.launch {
            var retryAttempt = 0
            var everConnected = false
            val maxRetries = maxRetriesOverride ?: 5
            while (isActive && !userStopped) {
                var active: ObdTransport? = null
                try {
                    active = factory()
                    transport = active
                    active.connect()
                    logConsole("CONNECTED -> ${active.name}")
                    refuelDetector.onSessionStart()
                    everConnected = true
                    retryAttempt = 0

                    // Robust ELM327 v1.5 Handshake
                    val atz = execAt(active, "ATZ", 1800L)
                    val firmwareMatch = atz.lines().firstOrNull {
                        it.contains("ELM", true) || it.contains("STN", true) || it.contains("OBD", true)
                    }?.trim()
                    val firmware = firmwareMatch ?: "ELM327 v1.5"
                    execAt(active, "ATE0")
                    execAt(active, "ATL0")
                    execAt(active, "ATS0")
                    execAt(active, "ATH0")
                    execAt(active, "ATAL") // optional on clones
                    execAt(active, "ATAT2")  // aggressive adaptive timing: shorter waits after each answer
                    val protoCmd = "ATSP${preferredProtocolCode.ifBlank { "0" }}"
                    execAt(active, protoCmd)

                    // Probe bus; if Auto (ATSP0) yields no data, retry Honda Fit native CAN 29-bit 500k (ATSP7)
                    var pid00Raw = execAt(active, "0100", 3500L)
                    var supported = Obd2ProtocolParser.parseSupportedPids(pid00Raw, 0x00).toMutableSet()
                    if (supported.isEmpty() && protoCmd == "ATSP0") {
                        // Honda Fit (GE8) speaks ISO 15765-4 CAN 11-bit 500k: try ATSP6 before the 29-bit ATSP7.
                        for ((code, desc) in listOf("6" to "CAN 11-bit 500k (Honda Fit)", "7" to "CAN 29-bit 500k")) {
                            logConsole("RETRY -> ATSP$code ($desc)")
                            execAt(active, "ATSP$code")
                            pid00Raw = execAt(active, "0100", 3500L)
                            supported = Obd2ProtocolParser.parseSupportedPids(pid00Raw, 0x00).toMutableSet()
                            if (supported.isNotEmpty()) break
                        }
                    }
                    val protoRaw = execAt(active, "ATDP")
                    val protoName = protoRaw.replace(">", "").trim().ifBlank { "ISO 15765-4 CAN" }
                    val atrv = Obd2ProtocolParser.parseBatteryVoltage(execAt(active, "ATRV")) ?: 0f

                    if (firmwareMatch == null && atrv <= 5.0f && supported.isEmpty()) {
                        error("Adaptador não respondeu ao protocolo ELM327 (ATZ/ATRV)")
                    }

                    retryAttempt = 0

                    discoverExtendedPidBlocks(active, supported)
                    val supportedHex = supported.sorted().map { String.format(Locale.US, "01%02X", it) }
                    if (supported.isNotEmpty()) {
                        Log.i(TAG, "SUPPORTED_PIDS (${supported.size}): ${supportedHex.joinToString(",")}")
                    }

                    // Read VIN, OBD Standard & Readiness & initial DTCs once on connect (when ECU responds)
                    val vin = if (supported.isNotEmpty()) {
                        Obd2ProtocolParser.parseVin0902(execAt(active, "0902", 2200L)) ?: ""
                    } else ""
                    val obdStd = if (supported.isNotEmpty()) {
                        Obd2ProtocolParser.parseObdStandard011C(execAt(active, "011C")) ?: ""
                    } else ""
                    val readiness = if (supported.isNotEmpty()) {
                        Obd2ProtocolParser.parseMonitorStatus0101(execAt(active, "0101"))
                    } else null

                    val initialStatusMsg = if (supported.isEmpty()) {
                        "ELM327 conectado (${String.format(Locale.US, "%.1f", atrv)}V) • Aguardando ignição/ECU"
                    } else {
                        "Conectado • $protoName • ${supported.size} PIDs"
                    }

                    _state.update {
                        it.copy(
                            status = ObdConnectionStatus.CONNECTED,
                            adapterFirmware = firmware,
                            protocolName = protoName,
                            obdStandard = obdStd,
                            vin = vin,
                            supportedPidCount = supported.size,
                            supportedPidHexList = supportedHex,
                            batteryVoltage = atrv,
                            milOn = readiness?.milOn ?: false,
                            readinessMonitors = readiness?.monitors ?: emptyList(),
                            statusMessage = initialStatusMsg
                        )
                    }

                    if (supported.isNotEmpty()) {
                        readDtcsInternal(active)
                    }
                    lastFuelSampleElapsedMs = SystemClock.elapsedRealtime()

                    var cycle = 0
                    var batchMode: Boolean? = null
                    // Measured on the car (BLE, priority HIGH): speed/rpm request ~35-60 ms. An 80 ms
                    // idle gap per cycle used to cost more than the request itself.
                    val loopDelayMs = if (transportType == ObdTransportType.BLE) 10L else 15L
                    var lightCount = 0
                    while (isActive && !userStopped && active.isConnected()) {
                        if (pausePollingForDiag) {
                            delay(120L)
                            continue
                        }

                        if (supported.isEmpty()) {
                            if (cycle % 4 == 0) {
                                Obd2ProtocolParser.parseBatteryVoltage(execAt(active, "ATRV"))?.let { battV ->
                                    _state.update { cur -> cur.copy(batteryVoltage = battV) }
                                }
                                val probeRaw = execAt(active, "0100", 2500L)
                                val probeSupported = Obd2ProtocolParser.parseSupportedPids(probeRaw, 0x00).toMutableSet()
                                if (probeSupported.isNotEmpty()) {
                                    supported.addAll(probeSupported)
                                    discoverExtendedPidBlocks(active, supported)
                                    val awakenedHex = supported.sorted().map { String.format(Locale.US, "01%02X", it) }
                                    Log.i(TAG, "SUPPORTED_PIDS (${supported.size}): ${awakenedHex.joinToString(",")}")
                                    val awakenedProto = execAt(active, "ATDP").replace(">", "").trim().ifBlank { protoName }
                                    val awakenedVin = Obd2ProtocolParser.parseVin0902(execAt(active, "0902", 2200L)) ?: ""
                                    val awakenedStd = Obd2ProtocolParser.parseObdStandard011C(execAt(active, "011C")) ?: ""
                                    val awakenedReadiness = Obd2ProtocolParser.parseMonitorStatus0101(execAt(active, "0101"))
                                    _state.update { cur ->
                                        cur.copy(
                                            protocolName = awakenedProto,
                                            obdStandard = awakenedStd.ifBlank { cur.obdStandard },
                                            vin = awakenedVin.ifBlank { cur.vin },
                                            supportedPidCount = supported.size,
                                            supportedPidHexList = awakenedHex,
                                            milOn = awakenedReadiness?.milOn ?: cur.milOn,
                                            readinessMonitors = awakenedReadiness?.monitors ?: cur.readinessMonitors,
                                            statusMessage = "Conectado • $awakenedProto • ${supported.size} PIDs"
                                        )
                                    }
                                    readDtcsInternal(active)
                                    lastFuelSampleElapsedMs = SystemClock.elapsedRealtime()
                                }
                            }
                            cycle++
                            delay(500L)
                            continue
                        }

                        if (batchMode == null) {
                            batchMode = detectBatchSupport(active, supported)
                            logConsole("BATCH_MODE -> ${if (batchMode == true) "multi-PID CAN (ate 6 PIDs por pedido)" else "um PID por pedido"}")
                            responseCountOk = detectResponseCount(active)
                            logConsole("RESPONSE_COUNT -> ${if (responseCountOk) "suportado" else "nao suportado"}")
                            // A/B on the real car: 15 s with "count + separate speed/rpm request",
                            // 15 s with plain batches; keep whichever reads speed more often.
                            benchStartMs = SystemClock.elapsedRealtime()
                            benchSamplesA = 0; benchSamplesB = 0
                            useCountPath = responseCountOk
                            benchDone = !responseCountOk
                        }
                        // One round trip for everything this cycle needs (CAN multi-PID).
                        if (!benchDone) {
                            val el = SystemClock.elapsedRealtime() - benchStartMs
                            when {
                                el < 15_000L -> useCountPath = true
                                el < 30_000L -> useCountPath = false
                                else -> {
                                    benchDone = true
                                    val a = benchSamplesA / 15f; val b = benchSamplesB / 15f
                                    useCountPath = a > b * 1.05f
                                    logConsole(String.format(Locale.US, "OBD_BENCH -> com contagem %.1f leituras/s, sem %.1f/s: usando %s",
                                        a, b, if (useCountPath) "contagem + pedido rapido" else "lotes simples"))
                                }
                            }
                        }
                        // Fast path: speed + rpm alone every cycle; everything else (slow-changing,
                        // multi-frame and slower over BLE) only every 3rd cycle.
                        val fastPath = responseCountOk && useCountPath
                        // 5 light cycles (speed + rpm only) per heavy one (all the other values).
                        val heavyCycle = !fastPath || lightCount >= 5
                        val reader = CycleReader(active, batchMode == true, fastPath, heavyCycle)
                        reader.prefetch(plannedPids(cycle, supported))

                        // The ECU's distance counter (whole km since codes were cleared) keeps the
                        // odometer honest: it counts while we are off or reconnecting.
                        if (supported.contains(0x31) && SystemClock.elapsedRealtime() - lastDistanceCounterReadMs > 8_000L) {
                            lastDistanceCounterReadMs = SystemClock.elapsedRealtime()
                            Obd2ProtocolParser.parseDistanceSinceClearKm(execAt(active, "0131"))?.let { km ->
                                if (!distanceCounterLogged) { distanceCounterLogged = true; logConsole("0131 -> contador de distância da ECU: $km km") }
                                telemetryEngine.onEcuDistanceCounter(km)
                            }
                        }

                        // Mode 06 misfire counters per cylinder: change slowly, read once a minute.
                        if (SystemClock.elapsedRealtime() - lastMisfireReadMs > 60_000L) {
                            lastMisfireReadMs = SystemClock.elapsedRealtime()
                            readMisfires(active)
                        }

                        // Periodic DTC scan (03/07/0A + 0101 + freeze frame, ~10 requests): a fault
                        // that appears while driving shows up without the user tapping "Ler DTC".
                        if (SystemClock.elapsedRealtime() - lastDtcScanMs > DTC_RESCAN_MS) {
                            try {
                                readDtcsInternal(active)
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (err: Throwable) {
                                logConsole("DTC_SCAN periodico falhou -> ${err.message}")
                            }
                        }

                        // Ultra-fast tier every cycle: Speed 010D + RPM 010C (+ MAF and commanded
                        // lambda for the fuel integration; batched in the same CAN request).
                        var cmdLambda: Float? = null
                        val speed = Obd2ProtocolParser.parseSpeedKmh(reader.get("010D"))
                        if (speed != null) {
                            if (!benchDone) { if (useCountPath) benchSamplesA++ else benchSamplesB++ }
                            telemetryEngine.updateObdSpeed(speed.toFloat())
                        }
                        val rpm = Obd2ProtocolParser.parseRpm(reader.get("010C"))
                        if (rpm != null) _liveRpm.value = rpm

                        var throttle: Int? = _state.value.throttlePercent
                        var load: Int? = _state.value.engineLoadPercent
                        var maf = _state.value.mafGramsPerSec
                        var map = _state.value.mapKpa
                        var baro = _state.value.barometricKpa
                        var fuelPress = _state.value.fuelPressureKpa
                        var stft = _state.value.stftB1Percent
                        var timing = _state.value.timingAdvanceDeg
                        var fuelSysLabel = _state.value.fuelSystemStatusLabel
                        var dfcoActive = _state.value.isDecelFuelCut
                        var fuelSysFault = _state.value.fuelSystemHasFault
                        var ecuFuelRate: Float? = null

                        if (supported.contains(0x10)) {
                            Obd2ProtocolParser.parseMafGramsPerSec(reader.get("0110"))?.let { maf = it }
                        }
                        if (supported.contains(0x44)) {
                            cmdLambda = Obd2ProtocolParser.parseCommandedLambda0144(reader.get("0144"))
                        }
                        // Medium tier staggered across 4 slots to keep BLE latency crisp
                        when (cycle % 4) {
                            0 -> {
                                if (supported.contains(0x11)) {
                                    Obd2ProtocolParser.parseThrottlePercent(reader.get("0111"))?.let { throttle = relativeThrottle(it) }
                                }
                                if (supported.contains(0x04)) {
                                    Obd2ProtocolParser.parseEngineLoadPercent(reader.get("0104"))?.let { load = it }
                                }
                            }
                            1 -> {
                                if (supported.contains(0x03)) {
                                    Obd2ProtocolParser.parseFuelSystemStatus0103(reader.get("0103"))?.let { fs ->
                                        fuelSysLabel = fs.label
                                        dfcoActive = fs.isDecelFuelCut
                                        fuelSysFault = fs.hasSystemFault
                                    }
                                }
                                if (supported.contains(0x5E)) {
                                    ecuFuelRate = Obd2ProtocolParser.parseEngineFuelRateLitersPerHour(reader.get("015E"))
                                }
                            }
                            2 -> {
                                if (supported.contains(0x0B)) {
                                    Obd2ProtocolParser.parseMapKpa(reader.get("010B"))?.let { map = it }
                                }
                            }
                            3 -> {
                                if (supported.contains(0x06)) {
                                    Obd2ProtocolParser.parseShortTermFuelTrimB1(reader.get("0106"))?.let { stft = it }
                                }
                                if (supported.contains(0x0E)) {
                                    Obd2ProtocolParser.parseTimingAdvanceDeg(reader.get("010E"))?.let { timing = it }
                                }
                            }
                        }

                        var coolant = _state.value.coolantTempC
                        var iat = _state.value.intakeAirTempC
                        var ltft = _state.value.ltftB1Percent
                        var o2s1 = _state.value.o2VoltageB1S1
                        var lambdaEq = _state.value.lambdaEquivRatio
                        var o2s2 = _state.value.o2VoltageB1S2
                        var ecuV = _state.value.ecuVoltage
                        var battV = _state.value.batteryVoltage
                        var fuelLvl = _state.value.fuelLevelPercent
                        var fuelLvlFresh = false
                        var oilTemp = _state.value.oilTempC
                        var ambientTemp = _state.value.ambientTempC
                        var catalystTemp = _state.value.catalystTempC
                        var ethanolPct = _state.value.ethanolPercent
                        var runTime = _state.value.runTimeSeconds

                        // Slow tier staggered across 4 sub-slots (every 12th cycle -> 3 PIDs per tick)
                        if (heavyCycle && cycle % 12 == 0) {
                            when ((cycle / 12) % 4) {
                                0 -> {
                                    Obd2ProtocolParser.parseCoolantTempC(reader.get("0105"))?.let { coolant = it }
                                    if (supported.contains(0x0F)) {
                                        Obd2ProtocolParser.parseIntakeAirTempC(reader.get("010F"))?.let { iat = it }
                                    }
                                    if (supported.contains(0x07)) {
                                        Obd2ProtocolParser.parseLongTermFuelTrimB1(reader.get("0107"))?.let { ltft = it }
                                    }
                                }
                                1 -> {
                                    if (supported.contains(0x24)) {
                                        Obd2ProtocolParser.parseO2WidebandLambda0124(reader.get("0124"))?.let { (lam, v) ->
                                            lambdaEq = lam
                                            o2s1 = v
                                        }
                                    } else if (supported.contains(0x34)) {
                                        Obd2ProtocolParser.parseO2WidebandLambda0134(reader.get("0134"))?.let { (lam, _) ->
                                            lambdaEq = lam
                                        }
                                    } else if (supported.contains(0x14)) {
                                        Obd2ProtocolParser.parseO2VoltageB1S1(reader.get("0114"))?.let { o2s1 = it }
                                    }
                                    if (supported.contains(0x15)) {
                                        Obd2ProtocolParser.parseO2VoltageB1S2(reader.get("0115"))?.let { o2s2 = it }
                                    }
                                    if (supported.contains(0x3C)) {
                                        Obd2ProtocolParser.parseCatalystTempB1S1C(reader.get("013C"))?.let { catalystTemp = it }
                                    }
                                }
                                2 -> {
                                    if (supported.contains(0x42)) {
                                        Obd2ProtocolParser.parseEcuVoltage(reader.get("0142"))?.let { ecuV = it }
                                    }
                                    Obd2ProtocolParser.parseBatteryVoltage(active.sendCommand("ATRV"))?.let { battV = it }
                                    if (supported.contains(0x2F)) {
                                        Obd2ProtocolParser.parseFuelLevelPercent(reader.get("012F"))?.let { fuelLvl = it; fuelLvlFresh = true }
                                    }
                                }
                                3 -> {
                                    if (supported.contains(0x52)) {
                                        Obd2ProtocolParser.parseEthanolPercent0152(reader.get("0152"))?.let { ethanolPct = it }
                                    }
                                    if (supported.contains(0x5C)) {
                                        Obd2ProtocolParser.parseOilTempC(reader.get("015C"))?.let { oilTemp = it }
                                    }
                                    if (supported.contains(0x1F)) {
                                        Obd2ProtocolParser.parseRunTimeSeconds(reader.get("011F"))?.let { runTime = it }
                                    }
                                    if (supported.contains(0x33)) {
                                        Obd2ProtocolParser.parseBarometricKpa(reader.get("0133"))?.let { baro = it }
                                    }
                                    if (supported.contains(0x46)) {
                                        Obd2ProtocolParser.parseAmbientTempC(reader.get("0146"))?.let { ambientTemp = it }
                                    }
                                    if (supported.contains(0x0A)) {
                                        Obd2ProtocolParser.parseFuelPressureKpa(reader.get("010A"))?.let { fuelPress = it }
                                    }
                                }
                            }
                        }

                        val effRpm = rpm ?: _state.value.rpm
                        val effSpeed = speed ?: _state.value.speedKmh
                        val effLoad = load ?: _state.value.engineLoadPercent
                        val effThrottle = throttle ?: _state.value.throttlePercent
                        val gear = Obd2ProtocolParser.estimateHondaFitGear(effRpm, effSpeed)

                        val fuelMetrics = integrateFuelMetrics(
                            ecuFuelRateLph = ecuFuelRate,
                            maf = maf,
                            map = map,
                            rpm = effRpm,
                            speedKmh = effSpeed,
                            iat = iat,
                            stft = stft,
                            ltft = ltft,
                            throttle = effThrottle,
                            load = effLoad,
                            coolant = coolant,
                            fuelLevel = fuelLvl,
                            ethanolPercent = ethanolPct,
                            isDecelFuelCut = dfcoActive,
                            lambda = cmdLambda ?: lambdaEq
                        )
                        if (fuelLvlFresh) fuelLvl?.let { refuelDetector.onFuelLevel(it, effSpeed) }
                        fuelQuality.onSample(
                            rpm = effRpm, loadPercent = effLoad, speedKmh = effSpeed, coolantC = coolant,
                            stftPercent = stft, timingDeg = timing,
                            closedLoop = fuelSysLabel.contains("Fechada") && !fuelSysFault,
                            odometerKm = telemetryEngine.state.value.odometerKm
                        )

                        _state.update { cur ->
                            val next = cur.copy(
                                rpm = effRpm,
                                speedKmh = effSpeed,
                                estimatedGear = gear,
                                coolantTempC = coolant,
                                intakeAirTempC = iat,
                                oilTempC = oilTemp,
                                ambientTempC = ambientTemp,
                                catalystTempC = catalystTemp,
                                engineLoadPercent = effLoad,
                                throttlePercent = effThrottle,
                                timingAdvanceDeg = timing,
                                mafGramsPerSec = maf,
                                mapKpa = map,
                                barometricKpa = baro,
                                fuelPressureKpa = fuelPress,
                                stftB1Percent = stft,
                                ltftB1Percent = ltft,
                                ethanolPercent = ethanolPct,
                                fuelSystemStatusLabel = fuelSysLabel,
                                isDecelFuelCut = dfcoActive,
                                fuelSystemHasFault = fuelSysFault,
                                o2VoltageB1S1 = o2s1,
                                lambdaEquivRatio = lambdaEq,
                                o2VoltageB1S2 = o2s2,
                                batteryVoltage = battV,
                                ecuVoltage = ecuV,
                                fuelLevelPercent = fuelLvl,
                                runTimeSeconds = runTime,
                                fuelMetrics = fuelMetrics
                            )
                            next.copy(healthReport = VehicleHealthAnalyzer.analyze(next))
                        }
                        writeCsvRowIfActive()
                        // Tiers rotate on heavy cycles only, so every slow value keeps its turn.
                        if (heavyCycle) { cycle++; lightCount = 0 } else lightCount++
                        delay(loopDelayMs)
                    }
                    if (isActive && !userStopped && !active.isConnected()) {
                        error("Conexão perdida com ${active.name}")
                    }
                    break
                } catch (ce: CancellationException) {
                    throw ce
                } catch (err: Throwable) {
                    telemetryEngine.updateObdSpeed(null)
                    if (userStopped) break
                    // In the car the scanner loses power with the ignition: once it has worked in this
                    // session, keep waiting for it indefinitely instead of giving up after 5 tries.
                    // A Bluetooth scanner the driver paired is expected to be off with the ignition:
                    // keep trying it forever as well (slow backoff after the first attempts).
                    val pairedBluetooth = transportType == ObdTransportType.BLE ||
                        transportType == ObdTransportType.BLUETOOTH_CLASSIC
                    val keepWaiting = (everConnected || pairedBluetooth) && !quietOnFail
                    val canRetry = retryAttempt < maxRetries || keepWaiting
                    if (canRetry) {
                        retryAttempt++
                        val backoffMs = when (retryAttempt) {
                            1 -> 2500L
                            2 -> 4000L
                            in 3..5 -> 6000L
                            else -> 15000L
                        }
                        logConsole("RECONNECT ($retryAttempt${if (keepWaiting) "" else "/$maxRetries"}) -> ${err.message}")
                        _state.update {
                            it.copy(
                                status = ObdConnectionStatus.CONNECTING,
                                statusMessage = if (keepWaiting && retryAttempt > maxRetries)
                                    "Aguardando scanner (ignição desligada?)"
                                else "Reconectando ($retryAttempt/$maxRetries)..."
                            )
                        }
                        delay(backoffMs)
                    } else {
                        logConsole("ERROR -> ${err.message}")
                        _state.update {
                            it.copy(
                                status = if (quietOnFail) ObdConnectionStatus.DISCONNECTED else ObdConnectionStatus.ERROR,
                                statusMessage = if (quietOnFail) {
                                    "Scanner não encontrado nesta rede Wi-Fi — conecte ao Wi-Fi do scanner"
                                } else {
                                    err.message ?: "Falha na comunicação com o scanner OBD2"
                                }
                            )
                        }
                        break
                    }
                } finally {
                    runCatching { active?.close() }
                    if (transport === active) {
                        transport = null
                    }
                }
            }
        }
    }

    /**
     * Honda reports ABSOLUTE throttle position (PID 11): the real Fit reads ~14% with the pedal
     * released. Learn the closed-throttle baseline (lowest value seen, 5..20%) and expose the
     * opening relative to it, so "0%" means pedal released everywhere in the app.
     */
    @Volatile private var closedThrottleRaw = 14

    private fun relativeThrottle(raw: Int): Int {
        if (raw in 5 until closedThrottleRaw) closedThrottleRaw = raw
        val base = closedThrottleRaw
        return (((raw - base).coerceAtLeast(0)) * 100 / (100 - base)).coerceIn(0, 100)
    }

    /**
     * Per-cylinder misfire counts (Mode 06, MIDs A2..A5). The ECU counts misfires long before it
     * sets P0301..P0304: on the Fit a weak ignition coil or spark plug shows up here first.
     */
    private fun readMisfires(active: ObdTransport) {
        val mids = misfireMids ?: runCatching {
            Obd2ProtocolParser.parseMode06SupportedA0(active.sendCommand("06A0", 1500L))
                .filter { it in 0xA2..0xAD }.toSet()
        }.getOrDefault(emptySet()).also {
            misfireMids = it
            logConsole("MODE06 misfire MIDs -> ${if (it.isEmpty()) "nenhum" else it.sorted().joinToString { m -> "%02X".format(m) }}")
        }
        if (mids.isEmpty()) {
            _state.update { it.copy(misfires = emptyList()) }
            return
        }
        val list = mids.sorted().map { mid ->
            val tests = runCatching { Obd2ProtocolParser.parseMode06(active.sendCommand(String.format(Locale.US, "06%02X", mid), 1500L), mid) }
                .getOrDefault(emptyList())
            CylinderMisfire(
                cylinder = mid - 0xA1,
                currentCycle = tests.firstOrNull { it.tid == 0x0C }?.value,
                average10Cycles = tests.firstOrNull { it.tid == 0x0B }?.value
            )
        }
        _state.update { it.copy(misfires = list) }
    }

    /** Exactly the PIDs the polling cycle below will read, so they can be fetched in batches. */
    private fun plannedPids(cycle: Int, s: Set<Int>): List<Int> {
        val l = mutableListOf(0x0D, 0x0C)
        if (0x10 in s) l += 0x10
        if (0x44 in s) l += 0x44
        when (cycle % 4) {
            0 -> l += listOf(0x11, 0x04)
            1 -> l += listOf(0x03, 0x5E)
            2 -> l += listOf(0x0B)
            3 -> l += listOf(0x06, 0x0E)
        }
        if (cycle % 12 == 0) {
            when ((cycle / 12) % 4) {
                0 -> l += listOf(0x05, 0x0F, 0x07)
                1 -> {
                    l += when {
                        0x24 in s -> 0x24
                        0x34 in s -> 0x34
                        else -> 0x14
                    }
                    l += listOf(0x15, 0x3C)
                }
                2 -> l += listOf(0x42, 0x2F)
                3 -> l += listOf(0x52, 0x5C, 0x1F, 0x33, 0x46, 0x0A)
            }
        }
        return l.filter { it == 0x0D || it == 0x0C || it == 0x05 || it in s }.distinct()
    }

    /** CAN ECUs answer several PIDs in one request; verify the adapter/ECU pair really does. */
    /**
     * ELM327: a trailing digit tells how many answers to wait for ("010D0C1"). Without it the
     * adapter waits its whole receive timeout for other ECUs after every reply, which caps the
     * rate at ~4-5 requests/s. Only used for single-frame answers (<= 7 data bytes).
     */
    @Volatile private var responseCountOk = false
    @Volatile private var useCountPath = false
    @Volatile private var benchDone = true
    @Volatile private var benchStartMs = 0L
    @Volatile private var benchSamplesA = 0
    @Volatile private var benchSamplesB = 0

    private fun detectResponseCount(active: ObdTransport): Boolean = runCatching {
        val raw = active.sendCommand("010D1", 1500L)
        !raw.contains("?") && Obd2ProtocolParser.parseSpeedKmh(raw) != null
    }.getOrDefault(false)

    private fun detectBatchSupport(active: ObdTransport, supported: Set<Int>): Boolean {
        val proto = _state.value.protocolName
        if (!proto.contains("15765") && !proto.contains("CAN", ignoreCase = true)) return false
        if (0x0C !in supported || 0x0D !in supported) return false
        return runCatching {
            val raw = active.sendCommand("010C0D", 1500L)
            Obd2ProtocolParser.splitMultiPid01(raw, listOf(0x0C, 0x0D)).size == 2
        }.getOrDefault(false)
    }

    /** Per-cycle cache: batched answers first, single requests for anything missing. */
    private class CycleReader(
        private val t: ObdTransport,
        private val batch: Boolean,
        private val countOk: Boolean = false,
        private val heavy: Boolean = true
    ) {
        private val cache = HashMap<String, String>()

        /** Answer size: 41 + per PID (pid byte + data). <= 7 fits a single CAN frame. */
        private fun singleFrame(chunk: List<Int>): Boolean =
            1 + chunk.sumOf { 1 + (Obd2ProtocolParser.mode01DataLength(it) ?: 4) } <= 7

        fun prefetch(pids: List<Int>) {
            if (!batch || pids.size < 2) return
            // Speed + rpm first, alone in a single-frame request that returns immediately with the
            // response count; the rest (multi-frame) follows in batches of up to 6.
            val fast = pids.filter { it == 0x0D || it == 0x0C }
            val rest = pids.filter { it != 0x0D && it != 0x0C }
            val restChunks = if (heavy) rest.chunked(6) else emptyList()
            val chunks = (if (countOk && fast.isNotEmpty()) listOf(fast) + restChunks else pids.chunked(6))
                .filter { it.isNotEmpty() }
            chunks.forEach { chunk ->
                val suffix = if (countOk && singleFrame(chunk)) "1" else ""
                val cmd = "01" + chunk.joinToString("") { String.format(Locale.US, "%02X", it) } + suffix
                val raw = runCatching { t.sendCommand(cmd, 1500L) }.getOrDefault("")
                Obd2ProtocolParser.splitMultiPid01(raw, chunk).forEach { (pid, single) ->
                    cache[String.format(Locale.US, "01%02X", pid)] = single
                }
            }
        }

        fun get(cmd: String): String {
            cache[cmd]?.let { return it }
            // Light cycle: only speed/rpm go to the car; other values keep their last reading.
            if (!heavy && cmd != "010D" && cmd != "010C") return ""
            return t.sendCommand(if (countOk && cmd.length == 4) cmd + "1" else cmd)
        }
    }

    private fun discoverExtendedPidBlocks(active: ObdTransport, supported: MutableSet<Int>) {
        if (supported.contains(0x20)) {
            supported.addAll(Obd2ProtocolParser.parseSupportedPids(execAt(active, "0120"), 0x20))
        }
        if (supported.contains(0x40)) {
            supported.addAll(Obd2ProtocolParser.parseSupportedPids(execAt(active, "0140"), 0x40))
        }
        if (supported.contains(0x60)) {
            supported.addAll(Obd2ProtocolParser.parseSupportedPids(execAt(active, "0160"), 0x60))
        }
    }

    fun readDtcs() {
        if (_state.value.status == ObdConnectionStatus.SIMULATING) {
            toggleSimulatedFault(forceEnable = true)
            return
        }
        val active = transport
        if (active == null || !active.isConnected()) {
            _state.update { it.copy(statusMessage = "Conecte o scanner OBD2 para escanear falhas") }
            return
        }
        scope.launch {
            pausePollingForDiag = true
            _state.update {
                it.copy(
                    isScanningDtcs = true,
                    statusMessage = "Escaneando falhas (Modos 03 / 07 / 0A / 02)..."
                )
            }
            try {
                delay(150L)
                readDtcsInternal(active)
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                logConsole("DTC SCAN ERROR -> ${err.message}")
                _state.update { it.copy(statusMessage = "Erro ao consultar falhas: ${err.message}") }
            } finally {
                pausePollingForDiag = false
                _state.update { it.copy(isScanningDtcs = false) }
            }
        }
    }

    private fun readDtcsInternal(active: ObdTransport) {
        lastDtcScanMs = SystemClock.elapsedRealtime()
        val status0101 = Obd2ProtocolParser.parseMonitorStatus0101(execAt(active, "0101", 2000L))
        val r03 = Obd2ProtocolParser.readDtcResponse(execAt(active, "03", 2500L), "43", DtcCategory.CONFIRMED)
        val r07 = Obd2ProtocolParser.readDtcResponse(execAt(active, "07", 2500L), "47", DtcCategory.PENDING)
        val r0A = Obd2ProtocolParser.readDtcResponse(execAt(active, "0A", 2500L), "4A", DtcCategory.PERMANENT)
        val distMil = Obd2ProtocolParser.parseDistanceWithMilKm(execAt(active, "0121"))
        val distClear = Obd2ProtocolParser.parseDistanceSinceClearKm(execAt(active, "0131"))

        // A read error keeps the previous list instead of reporting "no faults".
        val prev = _state.value
        val confirmed = if (r03.outcome == Obd2ProtocolParser.DtcReadOutcome.ERROR) prev.confirmedDtcs else r03.codes
        val pending = if (r07.outcome == Obd2ProtocolParser.DtcReadOutcome.ERROR) prev.pendingDtcs else r07.codes
        val permanent = if (r0A.outcome == Obd2ProtocolParser.DtcReadOutcome.ERROR) prev.permanentDtcs else r0A.codes

        // Freeze frame 00: 0202 = DTC that stored it; 42 02 00 00 00 = no freeze frame stored.
        val raw0202 = execAt(active, "020200")
        val ffDtc = Obd2ProtocolParser.parseFreezeFrameDtc0202(raw0202)
        val ffAnswered = Obd2ProtocolParser.splitMessages(raw0202).any { it.bytes.size >= 2 && it.bytes[0] == 0x42 && it.bytes[1] == 0x02 }
        val ff = if (ffDtc != null || (!ffAnswered && confirmed.isNotEmpty())) {
            FreezeFrameSnapshot(
                dtcCode = ffDtc.orEmpty(),
                loadPercent = Obd2ProtocolParser.parseFreezeFrameLoad(execAt(active, "020400")),
                coolantTempC = Obd2ProtocolParser.parseFreezeFrameCoolant(execAt(active, "020500")),
                rpm = Obd2ProtocolParser.parseFreezeFrameRpm(execAt(active, "020C00")),
                speedKmh = Obd2ProtocolParser.parseFreezeFrameSpeed(execAt(active, "020D00"))
            ).takeIf { it.dtcCode.isNotEmpty() || it.rpm != null || it.speedKmh != null || it.coolantTempC != null || it.loadPercent != null }
        } else null

        fun label(r: Obd2ProtocolParser.DtcReadResult, notSupported: String) = when (r.outcome) {
            Obd2ProtocolParser.DtcReadOutcome.CODES -> "${r.codes.size}"
            Obd2ProtocolParser.DtcReadOutcome.NONE -> "0"
            Obd2ProtocolParser.DtcReadOutcome.NO_DATA -> notSupported
            Obd2ProtocolParser.DtcReadOutcome.ERROR -> "erro de leitura"
        }
        val nowStamp = SimpleDateFormat("dd/MM HH:mm:ss", Locale.US).format(Date())
        val scanSummary = "Último scan ($nowStamp): 03 confirmados: ${label(r03, "0")} • " +
            "07 pendentes: ${label(r07, "0")} • 0A permanentes: ${label(r0A, "não suportado")}"
        logConsole("DTC_SCAN -> $scanSummary")
        val ecuCount = status0101?.confirmedDtcCount
        val countMismatch = ecuCount != null && ecuCount > 0 && r03.outcome != Obd2ProtocolParser.DtcReadOutcome.CODES
        if (countMismatch) logConsole("DTC_SCAN -> 0101 informa $ecuCount DTC(s) mas o modo 03 não retornou códigos")
        val anyError = listOf(r03, r07, r0A).any { it.outcome == Obd2ProtocolParser.DtcReadOutcome.ERROR }

        _state.update { cur ->
            val next = cur.copy(
                milOn = status0101?.milOn ?: cur.milOn,
                readinessMonitors = status0101?.monitors ?: cur.readinessMonitors,
                confirmedDtcs = confirmed,
                pendingDtcs = pending,
                permanentDtcs = permanent,
                freezeFrame = ff,
                distanceWithMilKm = distMil ?: cur.distanceWithMilKm,
                distanceSinceClearKm = distClear ?: cur.distanceSinceClearKm,
                lastDtcScanSummary = scanSummary,
                statusMessage = when {
                    countMismatch -> "ECU informa $ecuCount falha(s) confirmada(s), mas a leitura do modo 03 falhou. Toque em Ler DTC novamente."
                    anyError && confirmed.isEmpty() && pending.isEmpty() && permanent.isEmpty() ->
                        "Leitura de falhas incompleta (erro de comunicação). Tente novamente."
                    confirmed.isEmpty() && pending.isEmpty() && permanent.isEmpty() -> "Varredura concluída: nenhuma falha (DTC)"
                    else -> "${confirmed.size} confirmada(s), ${pending.size} pendente(s), ${permanent.size} permanente(s)"
                }
            )
            next.copy(healthReport = VehicleHealthAnalyzer.analyze(next))
        }
    }

    fun clearDtcs() {
        if (_state.value.status == ObdConnectionStatus.SIMULATING) {
            toggleSimulatedFault(forceEnable = false)
            return
        }
        val active = transport
        if (active == null || !active.isConnected()) {
            _state.update { it.copy(statusMessage = "Conecte o scanner OBD2 para limpar falhas") }
            return
        }
        // Mode 04 with the engine running is refused by most ECUs (7F 04 22) and SAE J1979 asks
        // for ignition on / engine off: do not even send it while the engine turns.
        val rpmNow = maxOf(_liveRpm.value, _state.value.rpm)
        if (rpmNow > 300) {
            _state.update { it.copy(statusMessage = "Desligue o motor (deixe só a ignição ligada) para apagar os códigos. RPM atual: $rpmNow") }
            return
        }
        scope.launch {
            pausePollingForDiag = true
            _state.update {
                it.copy(
                    isScanningDtcs = true,
                    statusMessage = "Limpando memória de falhas (Modo 04)..."
                )
            }
            try {
                delay(150L)
                val resp04 = execAt(active, "04", 2500L)
                val accepted = Obd2ProtocolParser.splitMessages(resp04).any { it.bytes.firstOrNull() == 0x44 }
                if (!accepted) {
                    val negative = Obd2ProtocolParser.splitMessages(resp04)
                        .firstOrNull { it.bytes.size >= 3 && it.bytes[0] == 0x7F && it.bytes[1] == 0x04 }
                    val why = when (negative?.bytes?.get(2)) {
                        0x22 -> "ECU recusou: condições incorretas (motor ligado?)"
                        null -> "sem confirmação da ECU (${resp04.replace("\r", " ").replace(">", "").trim().take(24)})"
                        else -> String.format(Locale.US, "ECU recusou (código 7F 04 %02X)", negative.bytes[2])
                    }
                    logConsole("DTC CLEAR -> $why")
                    readDtcsInternal(active)
                    _state.update { it.copy(statusMessage = "Códigos NÃO apagados: $why") }
                    return@launch
                }
                delay(600L)
                _state.update { cur ->
                    val next = cur.copy(
                        milOn = false,
                        confirmedDtcs = emptyList(),
                        pendingDtcs = emptyList(),
                        freezeFrame = null,
                        statusMessage = "DTCs apagados (Modo 04). Monitores de prontidão reiniciados."
                    )
                    next.copy(healthReport = VehicleHealthAnalyzer.analyze(next))
                }
                readDtcsInternal(active)
                _state.update {
                    it.copy(statusMessage = "DTCs apagados (Modo 04). Monitores de prontidão reiniciados • ${it.statusMessage}")
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                logConsole("DTC CLEAR ERROR -> ${err.message}")
                _state.update { it.copy(statusMessage = "Falha ao limpar DTCs: ${err.message}") }
            } finally {
                pausePollingForDiag = false
                _state.update { it.copy(isScanningDtcs = false) }
            }
        }
    }

    fun toggleSimulatedFault(forceEnable: Boolean? = null) {
        val nextFault = forceEnable ?: !_state.value.simulatedFaultActive
        lastSavedFaultSim = nextFault
        _state.update { cur ->
            val confirmed = if (nextFault) {
                listOf(
                    DtcDatabase.resolve("P0133", DtcCategory.CONFIRMED),
                    DtcDatabase.resolve("P0420", DtcCategory.CONFIRMED)
                )
            } else emptyList()
            val pending = if (nextFault) {
                listOf(DtcDatabase.resolve("P0171", DtcCategory.PENDING))
            } else emptyList()

            val next = cur.copy(
                simulatedFaultActive = nextFault,
                milOn = nextFault,
                confirmedDtcs = confirmed,
                pendingDtcs = pending,
                freezeFrame = if (nextFault) FreezeFrameSnapshot("P0133", 48, 96, 2650, 74) else null,
                distanceWithMilKm = if (nextFault) 18 else 0
            )
            next.copy(healthReport = VehicleHealthAnalyzer.analyze(next))
        }
    }

    fun resetTripFuel() {
        tripLitersAccumulated = 0.0
        tripKmAccumulated = 0.0
        _state.update {
            it.copy(
                fuelMetrics = it.fuelMetrics.copy(
                    tripLitersUsed = 0.0,
                    tripDistanceKm = 0.0,
                    tripAvgKmPerLiter = 0f,
                    tripEstimatedCostBrl = 0.0
                )
            )
        }
    }

    fun startSimulation() {
        stop()
        logConsole("SIM -> Iniciando ECU Virtual ELM327 v1.5 (WF02H4)")
        logConsole("ATDP -> ISO 15765-4 (CAN 11/500)")
        logConsole("0100 -> 28 PIDs suportados descobertos")

        val simMonitors = listOf(
            ReadinessMonitor("Falha Ignição (Misfire)", true, true),
            ReadinessMonitor("Sistema Combustível", true, true),
            ReadinessMonitor("Componentes Gerais", true, true),
            ReadinessMonitor("Catalisador", true, !lastSavedFaultSim),
            ReadinessMonitor("Sistema EVAP", true, true),
            ReadinessMonitor("Sonda Lambda (O2)", true, !lastSavedFaultSim),
            ReadinessMonitor("Aquecedor Sonda O2", true, true),
            ReadinessMonitor("Sistema EGR / VVT", false, true)
        )

        _state.update {
            it.copy(
                status = ObdConnectionStatus.SIMULATING,
                deviceName = "Honda Fit 2013 1.4 LX (Sim)",
                adapterFirmware = "ELM327 v1.5",
                protocolName = "ISO 15765-4 CAN 29/500 (ATSP7)",
                obdStandard = "OBDBr-2 (Brasil)",
                vin = "1HGBH41JXMN109186",
                supportedPidCount = 29,
                readinessMonitors = simMonitors,
                statusMessage = "Simulação Honda Fit 1.4 LX ativa (pronta p/ testar sem scanner)"
            )
        }
        lastFuelSampleElapsedMs = SystemClock.elapsedRealtime()

        pollingJob = scope.launch {
            var t = 0.0
            var runSec = 420
            while (isActive) {
                t += 0.22
                runSec++
                val fault = _state.value.simulatedFaultActive
                val speed = telemetryEngine.state.value.speedKmh.toInt().coerceAtLeast(0)
                val rpm = if (speed <= 1) {
                    780 + (18 * sin(t * 0.9)).toInt()
                } else {
                    (1150 + speed * 28 + (160 * sin(t * 0.8)).toInt()).coerceIn(850, 5200)
                }
                val coolant = if (fault) 107 else (90 + (3 * sin(t * 0.12)).toInt())
                val iat = 34 + (3 * sin(t * 0.08)).toInt()
                val oil = coolant + 9
                val catalyst = if (fault) 935f else (615f + 45f * sin(t * 0.2).toFloat())
                val load = (18 + (speed / 2) + (6 * sin(t * 0.75)).toInt()).coerceIn(14, 88)
                val throttle = (12 + (speed / 3) + (4 * sin(t * 0.85)).toInt()).coerceIn(8, 78)
                val timing = (14.5f + 8f * sin(t * 0.6).toFloat())
                val maf = (2.8f + (rpm / 450f) * (load / 45f)).coerceIn(2.2f, 48f)
                val map = (32 + (load * 0.68f).toInt()).coerceIn(28, 102)
                val stft = if (fault) 11.4f else (1.8f * sin(t * 0.9).toFloat())
                val ltft = if (fault) 17.2f else 2.3f
                val ethanolPct = 27.5f
                val o2s1 = (0.45f + 0.35f * sin(t * 2.1).toFloat()).coerceIn(0.08f, 0.88f)
                val o2s2 = 0.68f
                val volt = if (fault) 12.6f else (14.1f + 0.1f * sin(t * 0.3).toFloat())
                val fuelLvl = 64.5f

                // Do NOT override TelemetryEngine speed from virtual sim so parked speed remains synced at 0 KM/H!
                val fuelMetrics = integrateFuelMetrics(
                    ecuFuelRateLph = null,
                    maf = maf,
                    map = map,
                    rpm = rpm,
                    speedKmh = speed,
                    iat = iat,
                    stft = stft,
                    ltft = ltft,
                    throttle = throttle,
                    load = load,
                    coolant = coolant,
                    fuelLevel = fuelLvl,
                    ethanolPercent = ethanolPct,
                    isDecelFuelCut = false
                )

                _state.update { cur ->
                    val next = cur.copy(
                        rpm = rpm,
                        speedKmh = speed,
                        coolantTempC = coolant,
                        intakeAirTempC = iat,
                        oilTempC = oil,
                        catalystTempC = catalyst,
                        ambientTempC = 28,
                        engineLoadPercent = load,
                        throttlePercent = throttle,
                        timingAdvanceDeg = timing,
                        mafGramsPerSec = maf,
                        mapKpa = map,
                        barometricKpa = 101,
                        fuelPressureKpa = 380,
                        stftB1Percent = stft,
                        ltftB1Percent = ltft,
                        ethanolPercent = ethanolPct,
                        fuelSystemStatusLabel = if (fault) "Malha Fechada (Com Falha O2)" else "Malha Fechada (Sonda O2)",
                        isDecelFuelCut = false,
                        fuelSystemHasFault = fault,
                        o2VoltageB1S1 = o2s1,
                        o2VoltageB1S2 = o2s2,
                        batteryVoltage = (volt * 10f).toInt() / 10f,
                        ecuVoltage = (volt * 10f).toInt() / 10f,
                        fuelLevelPercent = fuelLvl,
                        runTimeSeconds = runSec,
                        distanceSinceClearKm = 342,
                        fuelMetrics = fuelMetrics
                    )
                    next.copy(healthReport = VehicleHealthAnalyzer.analyze(next))
                }
                writeCsvRowIfActive()
                delay(220L)
            }
        }
    }

    fun stop() {
        userStopped = true
        pausePollingForDiag = false
        pollingJob?.cancel()
        pollingJob = null
        closeCsvLogger()
        runCatching { transport?.close() }
        transport = null
        telemetryEngine.updateObdSpeed(null)
        _state.update { cur ->
            val next = cur.copy(
                status = ObdConnectionStatus.DISCONNECTED,
                isScanningDtcs = false,
                rpm = 0,
                speedKmh = 0,
                estimatedGear = "--",
                engineLoadPercent = 0,
                throttlePercent = 0,
                simulatedFaultActive = false
            )
            next.copy(healthReport = VehicleHealthAnalyzer.analyze(next))
        }
    }

    fun sendRawCommand(command: String) {
        val clean = command.trim().uppercase(Locale.US)
        if (clean.isEmpty()) return

        if (_state.value.status == ObdConnectionStatus.SIMULATING) {
            val simReply = when (clean) {
                "ATZ" -> "ELM327 v1.5"
                "ATRV" -> "${_state.value.batteryVoltage}V"
                "ATDP" -> _state.value.protocolName
                "0100" -> "41 00 BE 3F A8 13"
                "0101" -> if (_state.value.milOn) "41 01 82 07 65 00" else "41 01 00 07 65 00"
                "0902" -> "014 0: 49 02 01 39 42 57 1: 5A 5A 5A 33 37 37 56 2: 54 30 30 34 32 35 31"
                else -> "SIM OK ($clean)"
            }
            logConsole("$clean -> $simReply")
            return
        }

        val active = transport
        if (active == null || !active.isConnected()) {
            logConsole("$clean -> [ERRO: scanner desconectado]")
            return
        }
        scope.launch {
            runCatching { execAt(active, clean, 1800L) }
                .onFailure { logConsole("$clean -> [ERRO: ${it.message}]") }
        }
    }

    fun toggleCsvLogging() {
        if (csvWriter != null) {
            closeCsvLogger()
            return
        }
        runCatching {
            val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "obd_logs").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val file = File(dir, "centralis_obd_$stamp.csv")
            val bw = BufferedWriter(FileWriter(file, true))
            bw.write("timestamp_ms,rpm,speed_kmh,coolant_c,iat_c,oil_c,catalyst_c,load_pct,throttle_pct,maf_gps,map_kpa,stft_pct,ltft_pct,voltage_v,km_per_l,liters_per_h\n")
            bw.flush()
            csvWriter = bw
            _state.update { it.copy(isCsvLogging = true, lastCsvPath = file.absolutePath) }
            logConsole("CSV -> Gravando em ${file.name}")
        }.onFailure { err ->
            logConsole("CSV ERRO -> ${err.message}")
        }
    }

    private fun closeCsvLogger() {
        runCatching { csvWriter?.flush(); csvWriter?.close() }
        csvWriter = null
        _state.update { it.copy(isCsvLogging = false) }
    }

    private fun writeCsvRowIfActive() {
        val bw = csvWriter ?: return
        val s = _state.value
        runCatching {
            bw.write(
                "${System.currentTimeMillis()},${s.rpm},${s.speedKmh},${s.coolantTempC},${s.intakeAirTempC}," +
                    "${s.oilTempC ?: ""},${s.catalystTempC ?: ""},${s.engineLoadPercent},${s.throttlePercent}," +
                    "${s.mafGramsPerSec ?: ""},${s.mapKpa ?: ""},${s.stftB1Percent},${s.ltftB1Percent}," +
                    "${s.ecuVoltage ?: s.batteryVoltage},${s.fuelMetrics.instantKmPerLiter},${s.fuelMetrics.instantLitersPerHour}\n"
            )
        }
    }

    private fun integrateFuelMetrics(
        ecuFuelRateLph: Float?,
        maf: Float?,
        map: Int?,
        rpm: Int,
        speedKmh: Int,
        iat: Int?,
        stft: Float,
        ltft: Float,
        throttle: Int,
        load: Int,
        coolant: Int,
        fuelLevel: Float?,
        ethanolPercent: Float?,
        isDecelFuelCut: Boolean,
        lambda: Float? = null
    ): FuelMetrics {
        val nowElapsed = SystemClock.elapsedRealtime()
        val dtSec = ((nowElapsed - lastFuelSampleElapsedMs) / 1000.0).coerceIn(0.0, 3.0)
        lastFuelSampleElapsedMs = nowElapsed

        val (rawLph, rawMethod) = FuelConsumptionCalculator.computeInstantFuelRateLph(
            ecuFuelRateLph = ecuFuelRateLph,
            mafGramsPerSec = maf,
            mapKpa = map,
            rpm = rpm,
            intakeAirTempC = iat,
            engineDisplacementL = engineDispL,
            fuelType = fuelType,
            stftPercent = stft,
            ltftPercent = ltft,
            ethanolPercent = ethanolPercent,
            isDecelFuelCut = isDecelFuelCut,
            throttlePercent = throttle,
            lambda = lambda,
            tankEthanolFraction = fuelLedger.state.value.ethanolFraction
        )
        // Model litres feed the fill-up calibration; the shown/accumulated value is corrected.
        val ledger = fuelLedger.state.value
        if (dtSec > 0.0 && rawLph > 0f) fuelLedger.addModelLiters((rawLph / 3600.0) * dtSec)
        val lphCorrected = rawLph * ledger.calibrationFactor.toFloat()
        // ~2 s smoothing: single samples swing a lot with throttle blips.
        smoothedLph = if (smoothedLph < 0f) lphCorrected else smoothedLph * 0.6f + lphCorrected * 0.4f
        val lph = if (rawLph == 0f) 0f else smoothedLph
        val method = rawMethod + when {
            ledger.calibrationSamples > 0 -> String.format(Locale.US, " • calibrado x%.2f", ledger.calibrationFactor)
            else -> " • sem calibração"
        }

        if (dtSec > 0.0) {
            tripLitersAccumulated += (lphCorrected / 3600.0) * dtSec
            tripKmAccumulated += (speedKmh / 3600.0) * dtSec
            longAverage = longAvg().add((lphCorrected / 3600.0) * dtSec, (speedKmh / 3600.0) * dtSec)
            saveLongAverage()
        }
        val longA = longAvg()

        val instantKmL = if (speedKmh >= 5 && lph > 0.05f) {
            (speedKmh / lph).coerceIn(0.5f, 45f)
        } else 0f

        val instantL100 = if (speedKmh >= 5) {
            ((lph * 100f) / speedKmh).coerceIn(1f, 60f)
        } else 0f

        val avgKmL = if (tripLitersAccumulated > 0.005 && tripKmAccumulated > 0.02) {
            (tripKmAccumulated / tripLitersAccumulated).toFloat().coerceIn(1f, 40f)
        } else instantKmL

        val eco = FuelConsumptionCalculator.computeEcoScore(rpm, throttle, load, speedKmh, coolant)
        // Range: the real km/L of the last full tank beats any estimate.
        val refKmL = ledger.lastRealKmPerLiter?.toFloat() ?: avgKmL
        val rangeKm = FuelConsumptionCalculator.computeRangeKm(fuelLevel, tankCapacityL, refKmL, instantKmL)

        return FuelMetrics(
            instantLitersPerHour = lph,
            instantKmPerLiter = instantKmL,
            instantLitersPer100Km = instantL100,
            tripLitersUsed = tripLitersAccumulated,
            tripDistanceKm = tripKmAccumulated,
            tripAvgKmPerLiter = avgKmL,
            tripEstimatedCostBrl = tripLitersAccumulated * fuelPriceBrl,
            avgKmPerLiter = longA.kmPerLiter ?: 0f,
            avgDistanceKm = longA.km,
            avgLitersUsed = longA.liters,
            avgSinceMs = longA.sinceMs,
            estimatedRangeKm = rangeKm,
            ecoScore = eco,
            calculationMethod = method
        )
    }

    // ------------------------------------------------------------------ CAN listening (steering-angle hunt)

    /**
     * Listens to the car's broadcast CAN messages through the scanner (monitor mode: nothing is
     * sent to the car's modules). Normal polling is paused meanwhile and the scanner is
     * re-initialised afterwards by dropping the link (the connect loop brings it back).
     */
    inner class CanListener internal constructor(private val t: ObdTransport) {
        /** "11" -> 11-bit ids (ATSP6), "29" -> 29-bit ids (ATSP7). */
        private val protos = linkedMapOf("11" to ("6" to 3), "29" to ("7" to 8))
        var current = ""; private set

        private fun stop() { runCatching { t.sendCommand("ATE0", 500) }; runCatching { t.sendCommand("ATE0", 500) } }

        /** Bench: one raw command and whatever came back (partial text included). */
        fun raw(cmd: String, ms: Long): String = runCatching { t.sendCommand(cmd, ms) }.getOrElse { "ERRO ${it.message}" }

        fun use(proto: String): Boolean {
            val (code, _) = protos[proto] ?: return false
            stop()
            t.sendCommand("ATSP$code", 1500); t.sendCommand("ATH1", 600); t.sendCommand("ATS0", 600)
            t.sendCommand("ATCAF0", 600); t.sendCommand("ATL0", 600)
            current = proto
            return true
        }

        /** One burst: whatever the scanner heard in [ms], optionally only one id. */
        fun listen(ms: Long, onlyId: String? = null): List<Pair<String, String>> {
            val idChars = protos[current]?.second ?: return emptyList()
            if (onlyId != null) t.sendCommand("ATCRA$onlyId", 600) else t.sendCommand("ATAR", 600)
            val dump = runCatching { t.sendCommand("ATMA", ms) }.getOrDefault("")
            stop()
            return CanSniff.parse(dump, idChars)
        }

        /** Every id on the bus for this protocol: plain bursts plus one burst per id range. */
        fun discover(): Set<String> {
            val ids = LinkedHashSet<String>()
            repeat(4) { listen(450).forEach { ids += it.first } }
            if (current == "11") for (b in 0..7) {
                t.sendCommand("ATCM700", 600); t.sendCommand("ATCF${b}00", 600)
                val dump = runCatching { t.sendCommand("ATMA", 350) }.getOrDefault("")
                stop()
                CanSniff.parse(dump, 3).forEach { ids += it.first }
            }
            t.sendCommand("ATAR", 600)
            return ids
        }
    }

    /** Runs [block] with the scanner in listening mode; false when no scanner is connected. */
    suspend fun withCanListener(block: suspend (CanListener) -> Unit): Boolean {
        val active = transport?.takeIf { it.isConnected() } ?: return false
        pausePollingForDiag = true
        return try {
            delay(400L)
            kotlinx.coroutines.withContext(Dispatchers.IO) { block(CanListener(active)) }
            true
        } finally {
            // Back to normal: drop the link so the usual connect sequence restores every setting.
            runCatching { active.sendCommand("ATE0", 500) }
            runCatching { active.sendCommand("ATAR", 600) }
            runCatching { active.sendCommand("ATCAF1", 600) }
            runCatching { active.close() }
            pausePollingForDiag = false
        }
    }

    private fun execAt(active: ObdTransport, cmd: String, timeoutMs: Long = 1200L): String {
        val resp = active.sendCommand(cmd, timeoutMs)
        val compact = resp.replace("\r", " ").replace("\n", " ").replace(">", "").trim()
        logConsole("$cmd -> ${compact.take(64)}")
        return resp
    }

    private fun logConsole(line: String) {
        Log.i(TAG, line)
        synchronized(consoleRing) {
            if (consoleRing.size >= 40) consoleRing.removeFirst()
            consoleRing.addLast(line)
            _state.update { it.copy(protocolConsole = consoleRing.toList()) }
        }
    }
}
