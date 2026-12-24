package com.centralis.launcher.ui

import android.content.Context
import android.graphics.Rect
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.centralis.launcher.core.audio.AudioDspEngine
import com.centralis.launcher.core.clock.OfflineClockEngine
import com.centralis.launcher.core.embed.AppSlotCategory
import com.centralis.launcher.core.embed.EmbeddedAppManager
import com.centralis.launcher.core.maintenance.MaintenanceRepository
import com.centralis.launcher.core.media.UnifiedMediaController
import com.centralis.launcher.core.memory.MemoryOptimizer
import com.centralis.launcher.core.system.HeadUnitAdminManager
import com.centralis.launcher.core.system.TermuxBridgeManager
import com.centralis.launcher.core.obd.Obd2Manager
import com.centralis.launcher.core.prefs.CentralisPreferences
import com.centralis.launcher.core.prefs.CentralisSettings
import com.centralis.launcher.core.prefs.DriverSide
import com.centralis.launcher.core.prefs.FuelType
import com.centralis.launcher.core.prefs.InternalSlotIds
import com.centralis.launcher.core.prefs.ObdTransportType
import com.centralis.launcher.core.prefs.SpeedUnit
import com.centralis.launcher.core.prefs.ThemeMode
import com.centralis.launcher.core.radio.CarRadioEngine
import com.centralis.launcher.core.sensors.DynamicsSensorEngine
import com.centralis.launcher.core.telemetry.TelemetryEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class CockpitTab(val route: String, val label: String) {
    HOME("home", "Cockpit"),
    MUSIC("music", "Música"),
    RADIO("radio", "Rádio"),
    PHONE("phone", "Telefone"),
    VIDEO("video", "Vídeos"),
    VEHICLE("vehicle", "Veículo"),
    APPS("apps", "Apps"),
    SETTINGS("settings", "Ajustes")
}

@HiltViewModel
class CockpitViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    val preferences: CentralisPreferences,
    val clockEngine: OfflineClockEngine,
    val telemetryEngine: TelemetryEngine,
    val obd2Manager: Obd2Manager,
    val dynamicsEngine: DynamicsSensorEngine,
    val audioDspEngine: AudioDspEngine,
    val maintenanceRepo: MaintenanceRepository,
    val embeddedAppManager: EmbeddedAppManager,
    val mediaController: UnifiedMediaController,
    val radioEngine: CarRadioEngine,
    val memoryOptimizer: MemoryOptimizer,
    val adminManager: HeadUnitAdminManager,
    val termuxBridge: TermuxBridgeManager,
    val headlightMonitor: com.centralis.launcher.core.system.HeadlightMonitor,
    val btBridge: com.centralis.launcher.core.bt.TopwayBtBridge,
    private val mediaResume: com.centralis.launcher.core.media.MediaResumeManager,
    val vehicleSignals: com.centralis.launcher.core.system.VehicleSignalsMonitor,
    val tripRecorder: com.centralis.launcher.core.obd.TripRecorder,
    val externalMedia: com.centralis.launcher.core.storage.ExternalMediaMonitor,
    private val tailscaleKeeper: com.centralis.launcher.core.system.TailscaleKeeper
) : ViewModel() {

    val settings: StateFlow<CentralisSettings> = preferences.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, CentralisSettings())

    private val _activeTab = MutableStateFlow(CockpitTab.HOME)
    val activeTab: StateFlow<CockpitTab> = _activeTab.asStateFlow()

    private val _dimmerActive = MutableStateFlow(false)
    val dimmerActive: StateFlow<Boolean> = _dimmerActive.asStateFlow()

    /** Single "now playing" view across phone Bluetooth audio, FM/AM radio and other apps. */
    val nowPlaying: StateFlow<com.centralis.launcher.core.media.NowPlaying> = combine(
        mediaController.mediaState,
        radioEngine.state,
        btBridge.state,
        radioEngine.auxActive
    ) { media, radio, bt, aux ->
        if (aux) com.centralis.launcher.core.media.NowPlaying(
            kind = com.centralis.launcher.core.media.NowPlayingKind.EXTERNAL, sourceLabel = "ENTRADA AUXILIAR",
            title = "Cabo P2", subtitle = "Som do aparelho ligado na entrada auxiliar", isPlaying = true
        ) else
        com.centralis.launcher.core.media.NowPlayingResolver.resolve(media, radio, bt) { pkg ->
            runCatching { embeddedAppManager.getAppLabel(pkg) }.getOrDefault(pkg)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, com.centralis.launcher.core.media.NowPlaying())

    /**
     * Steering-angle hunt (`--es can_sniff 1`): listen to the car's network with the wheel still,
     * then while the driver turns it, and write what changed to files/can_sniff.txt.
     */
    /** `--es can_raw 1`: what the scanner really hears on each CAN setting, raw, in files/can_raw.txt. */
    fun runCanRaw() {
        viewModelScope.launch {
            val out = java.io.File(appContext.getExternalFilesDir(null), "can_raw.txt")
            out.writeText("inicio\n")
            fun w(m: String) { runCatching { out.appendText(m + "\n") } }
            val ok = obd2Manager.withCanListener { can ->
                fun c(cmd: String, ms: Long = 800) { w("$cmd => " + can.raw(cmd, ms).replace("\r", "|").replace("\n", "|").take(1800)) }
                c("ATI"); c("ATDP"); c("ATDPN"); c("ATRV")
                for (p in listOf("6", "7", "8", "9")) {
                    w("---- protocolo $p")
                    c("ATSP$p", 1500); c("ATH1"); c("ATS0"); c("ATL1"); c("ATCAF0"); c("ATAR")
                    c("ATMA", 2500); c("ATE0", 600); c("ATE0", 600)
                    c("ATCRA221"); c("ATMA", 1500); c("ATE0", 600); c("ATE0", 600); c("ATAR")
                }
                w("FIM")
            }
            if (!ok) w("scanner não conectado")
        }
    }

    fun runSteeringHunt() {
        viewModelScope.launch {
            val out = java.io.File(appContext.getExternalFilesDir(null), "can_sniff.txt")
            out.writeText("iniciando\n")
            fun progress(m: String) { runCatching { out.appendText(m + "\n") }; android.util.Log.i("CanSniff", m) }
            val still = HashMap<String, MutableList<String>>(); val turning = HashMap<String, MutableList<String>>()
            val ids = LinkedHashMap<String, Set<String>>()
            val ok = obd2Manager.withCanListener { can ->
                for (proto in listOf("11", "29")) {
                    can.use(proto)
                    val found = can.discover()
                    ids[proto] = found
                    progress("protocolo $proto bits: ${found.size} IDs: ${found.take(60)}")
                }
                suspend fun sample(into: HashMap<String, MutableList<String>>, rounds: Int) {
                    repeat(rounds) {
                        for ((proto, set) in ids) {
                            if (set.isEmpty()) continue
                            can.use(proto)
                            for (id in set.take(48)) can.listen(180, id).forEach { (i, d) -> into.getOrPut("$proto:$i") { mutableListOf() } += d }
                        }
                    }
                }
                sample(still, 1)
                progress("parado: ${still.values.sumOf { it.size }} quadros")
                progress("AGORA: gire o volante devagar de um lado ao outro")
                sample(turning, 3)
                progress("girando: ${turning.values.sumOf { it.size }} quadros")
            }
            if (!ok) { progress("scanner não conectado"); return@launch }
            val found = com.centralis.launcher.core.obd.CanSniff.analyse(still, turning)
            out.writeText(com.centralis.launcher.core.obd.CanSniff.report(ids.mapValues { it.value.size }, still, turning, found) + "FIM\n")
        }
    }

    // ---- files (Centralis' own file manager, shown over the current tab)
    private val _filesOpen = MutableStateFlow(false)
    val filesOpen: StateFlow<Boolean> = _filesOpen.asStateFlow()
    fun openFiles() { _filesOpen.value = true }
    fun closeFiles() { _filesOpen.value = false }

    fun nowPlayingTogglePlay() {
        if (radioEngine.auxActive.value) { radioEngine.setAux(false); return }
        when (nowPlaying.value.kind) {
            com.centralis.launcher.core.media.NowPlayingKind.BT_PHONE -> btBridge.musicPlayPause()
            com.centralis.launcher.core.media.NowPlayingKind.RADIO,
            com.centralis.launcher.core.media.NowPlayingKind.WEB_RADIO -> radioEngine.togglePlayPause()
            com.centralis.launcher.core.media.NowPlayingKind.NONE -> openSlotApp(com.centralis.launcher.core.embed.AppSlotCategory.MUSIC)
            else -> mediaController.togglePlayPause()
        }
    }

    fun nowPlayingNext() {
        when (nowPlaying.value.kind) {
            com.centralis.launcher.core.media.NowPlayingKind.BT_PHONE -> btBridge.musicNext()
            com.centralis.launcher.core.media.NowPlayingKind.RADIO,
            com.centralis.launcher.core.media.NowPlayingKind.WEB_RADIO -> radioEngine.seekNext()
            else -> mediaController.nextTrack()
        }
    }

    fun nowPlayingPrevious() {
        when (nowPlaying.value.kind) {
            com.centralis.launcher.core.media.NowPlayingKind.BT_PHONE -> btBridge.musicPrevious()
            com.centralis.launcher.core.media.NowPlayingKind.RADIO,
            com.centralis.launcher.core.media.NowPlayingKind.WEB_RADIO -> radioEngine.seekPrev()
            else -> mediaController.previousTrack()
        }
    }

    fun nowPlayingOpen() {
        when (nowPlaying.value.kind) {
            com.centralis.launcher.core.media.NowPlayingKind.BT_PHONE -> selectTab(CockpitTab.PHONE)
            com.centralis.launcher.core.media.NowPlayingKind.RADIO,
            com.centralis.launcher.core.media.NowPlayingKind.WEB_RADIO -> openSlotApp(com.centralis.launcher.core.embed.AppSlotCategory.RADIO)
            else -> openSlotApp(com.centralis.launcher.core.embed.AppSlotCategory.MUSIC)
        }
    }

    fun toggleDimmer(active: Boolean) { _dimmerActive.value = active }

    init {
        externalMedia.start()
        tailscaleKeeper.start { settings.value.termuxAutoKeepAlive }
        headlightMonitor.start()
        btBridge.start()
        memoryOptimizer.registerTrimListener {
            embeddedAppManager.clearIconCache()
        }
        // Ignition on / boot: come back on the same radio station.
        mediaResume.start()
        viewModelScope.launch { nowPlaying.collect { mediaResume.onNowPlaying(it) } }
        // MCU battery voltage / handbrake alerts and "where I parked" on ignition off.
        vehicleSignals.start()
        tripRecorder.start()
        viewModelScope.launch {
            var prevMediaPlaying = false
            mediaController.mediaState.collect { media ->
                if (!prevMediaPlaying && media.isPlaying) {
                    radioEngine.deactivateHardwareAudio()
                }
                prevMediaPlaying = media.isPlaying
            }
        }
        viewModelScope.launch {
            settings.collect { s ->
                clockEngine.applyPreferences(
                    use24h = s.clock24h,
                    timeZoneId = s.timeZoneId,
                    manualOffsetMs = s.manualClockOffsetMs,
                    rootClockSyncEnabled = s.rootClockSyncEnabled
                )
            }
        }
    }

    fun selectTab(tab: CockpitTab) {
        _filesOpen.value = false
        _activeTab.value = tab
        if (tab == CockpitTab.RADIO && settings.value.radioPackage == InternalSlotIds.RADIO) {
            radioEngine.ensureHardwareConnected()
        }
        if (tab == CockpitTab.SETTINGS) {
            embeddedAppManager.refreshEnvironmentStatus()
            memoryOptimizer.refresh()
            adminManager.refresh()
            termuxBridge.refreshStatus(settings.value.termuxSshPubKey)
        }
    }

    fun selectTabByRoute(route: String?) {
        val match = CockpitTab.entries.firstOrNull { it.route == route } ?: return
        selectTab(match)
    }

    fun onStageBoundsMeasured(rect: Rect) {
        embeddedAppManager.updateStageBounds(rect)
    }

    fun openSlotApp(slot: AppSlotCategory) {
        val s = settings.value
        val pkg = when (slot) {
            AppSlotCategory.RADIO -> s.radioPackage
            AppSlotCategory.MUSIC -> s.musicPackage
            AppSlotCategory.NAVIGATION -> s.navPackage
            AppSlotCategory.VIDEO -> s.videoPrimaryPackage
        }
        if (pkg.isBlank() || pkg.startsWith("internal://")) {
            when (slot) {
                AppSlotCategory.RADIO -> selectTab(CockpitTab.RADIO)
                AppSlotCategory.MUSIC -> selectTab(CockpitTab.MUSIC)
                AppSlotCategory.NAVIGATION -> selectTab(CockpitTab.SETTINGS)   // no navigation app chosen yet
                AppSlotCategory.VIDEO -> selectTab(CockpitTab.VIDEO)
            }
        } else {
            embeddedAppManager.launchEmbedded(
                packageName = pkg,
                useStageBounds = s.freeformEmbedEnabled,
                enableOverlayDock = s.overlayBarEnabled
            )
        }
    }

    fun launchExternalPackage(packageName: String) {
        val s = settings.value
        embeddedAppManager.launchEmbedded(
            packageName = packageName,
            useStageBounds = s.freeformEmbedEnabled,
            enableOverlayDock = s.overlayBarEnabled
        )
    }

    fun setSpeedLimit(limitKmh: Int) = viewModelScope.launch { preferences.setSpeedLimitKmh(limitKmh) }
    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { preferences.setThemeMode(mode) }
    fun setDriverSide(side: DriverSide) = viewModelScope.launch { preferences.setDriverSide(side) }
    fun setSpeedUnit(unit: SpeedUnit) = viewModelScope.launch { preferences.setSpeedUnit(unit) }
    fun setClock24h(enabled: Boolean) = viewModelScope.launch { preferences.setClock24h(enabled) }
    fun setTimeZoneId(tz: String) = viewModelScope.launch { preferences.setTimeZoneId(tz) }
    fun setManualClockOffsetMs(ms: Long) = viewModelScope.launch { preferences.setManualClockOffsetMs(ms) }
    fun setRootClockSync(enabled: Boolean) = viewModelScope.launch { preferences.setRootClockSyncEnabled(enabled) }
    fun setOverlayBarEnabled(enabled: Boolean) = viewModelScope.launch { preferences.setOverlayBarEnabled(enabled) }
    fun setFreeformEmbedEnabled(enabled: Boolean) = viewModelScope.launch { preferences.setFreeformEmbedEnabled(enabled) }
    fun setLowRamStrict(enabled: Boolean) = viewModelScope.launch { preferences.setLowRamStrictMode(enabled) }
    fun setScvEnabled(enabled: Boolean) = viewModelScope.launch { preferences.setScvEnabled(enabled) }
    fun setScvSensitivity(level: Int) = viewModelScope.launch { preferences.setScvSensitivity(level) }
    fun setObdSimulation(enabled: Boolean) = viewModelScope.launch { preferences.setObdSimulationMode(enabled) }
    fun setObdTransportType(type: ObdTransportType) = viewModelScope.launch { preferences.setObdTransportType(type) }
    fun setObdWifiEndpoint(host: String, port: Int) = viewModelScope.launch { preferences.setObdWifiEndpoint(host, port) }
    fun setObdProtocolCode(code: String) = viewModelScope.launch { preferences.setObdProtocolCode(code) }
    fun setFuelType(type: FuelType) = viewModelScope.launch { preferences.setFuelType(type) }
    fun setEngineDisplacementL(liters: Float) = viewModelScope.launch { preferences.setEngineDisplacementL(liters) }
    fun setTankCapacityLiters(liters: Float) = viewModelScope.launch { preferences.setTankCapacityLiters(liters) }
    fun setFuelPricePerLiter(price: Float) = viewModelScope.launch { preferences.setFuelPricePerLiter(price) }

    /** Fill-up confirmed (auto-detected or manual): ledger, fuel-quality reference, price and fuel type. */
    fun registerRefuel(
        liters: Double,
        fuel: com.centralis.launcher.core.obd.PumpFuel,
        fullTank: Boolean,
        pricePerLiter: Double?,
        prompt: com.centralis.launcher.core.obd.RefuelPrompt?
    ) {
        val ledger = obd2Manager.fuelLedger
        val odo = telemetryEngine.state.value.odometerKm
        obd2Manager.fuelQuality.onRefuel(odo, fuel, ledger.state.value.history.firstOrNull()?.fuel)
        if (pricePerLiter != null) setFuelPricePerLiter(pricePerLiter.toFloat())
        setFuelType(if (fuel == com.centralis.launcher.core.obd.PumpFuel.ETANOL) FuelType.ETHANOL else FuelType.GASOLINE)
        ledger.registerRefuel(
            liters = liters,
            fuel = fuel,
            fullTank = fullTank,
            pricePerLiter = pricePerLiter,
            odometerKm = odo,
            fuelLevelPercentBefore = prompt?.levelBefore ?: obd2Manager.state.value.fuelLevelPercent,
            tankLiters = settings.value.tankCapacityLiters
        )
        obd2Manager.refuelDetector.dismissPrompt()
    }

    fun setTermuxSshPubKey(key: String) = viewModelScope.launch { preferences.setTermuxSshPubKey(key) }
    fun setTermuxAutoKeepAlive(enabled: Boolean) = viewModelScope.launch { preferences.setTermuxAutoKeepAlive(enabled) }
    fun setOdometerKm(km: Double) = telemetryEngine.calibrateOdometer(km)
    fun toggleVideoPin(pkg: String) = viewModelScope.launch { preferences.toggleVideoPinnedPackage(pkg) }
    fun setVideoPrimary(pkg: String) = viewModelScope.launch { preferences.setVideoPrimaryPackage(pkg) }

}
