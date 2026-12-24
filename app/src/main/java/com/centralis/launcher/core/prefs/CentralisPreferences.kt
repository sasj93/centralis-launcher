package com.centralis.launcher.core.prefs

import com.centralis.launcher.BuildConfig
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.TimeZone
import javax.inject.Inject
import javax.inject.Singleton

private val Context.centralisDataStore: DataStore<Preferences> by preferencesDataStore(name = "centralis_settings")

enum class ThemeMode { AUTO_SOLAR, OBSIDIAN_NIGHT, TITANIUM_DAY }
enum class DriverSide { LEFT, RIGHT }
enum class SpeedUnit { KMH, MPH }
enum class NavVoiceEngineMode(val label: String, val subtitle: String) {
    HYBRID_WAZE("Híbrido Waze Pro", "Clipes Gemini (0 MB RAM) + bipe de radar + nome de rua HD"),
    EMBEDDED_CLIPS("Clipes Gemini (0 MB RAM)", "Áudios pré-gravados ultraleves estilo Waze"),
    GOOGLE_HD("Google TTS HD (Automático)", "Força a melhor voz pt-BR do Google instalada")
}
enum class ObdTransportType(val label: String) {
    WIFI("Wi-Fi (WF02H4)"),
    BLE("Bluetooth 4.0 BLE"),
    BLUETOOTH_CLASSIC("Bluetooth Clássico")
}
enum class FuelType(
    val label: String,
    val stoichAfr: Float,
    val densityGramsPerLiter: Float
) {
    // Brazilian pump fuels. Gasolina C = E30 since Aug/2025 (30% anhydrous ethanol):
    // 0.687 x 14.6 + 0.313 x 9.0 (mass) = 12.85 : 1, ~759 g/L. Etanol hidratado ~93% ethanol by mass
    // (the water needs no air): 0.93 x 9.0 = 8.4 : 1, ~809 g/L.
    GASOLINE("Gasolina C (E30)", 12.85f, 759f),
    ETHANOL("Etanol hidratado", 8.39f, 809f),
    FLEX_50("Mistura 50/50", 10.55f, 784f),
    DIESEL("Diesel", 14.5f, 835f)
}

object InternalSlotIds {
    const val OFFLINE_NAV = "internal://offline_nav"
    const val RADIO = "internal://radio"
    const val NONE = ""
}

data class CentralisSettings(
    val radioPackage: String = InternalSlotIds.RADIO,
    val musicPackage: String = InternalSlotIds.NONE,
    val videoPrimaryPackage: String = InternalSlotIds.NONE,
    val videoPinnedPackages: List<String> = emptyList(),
    val navPackage: String = InternalSlotIds.OFFLINE_NAV,
    val themeMode: ThemeMode = ThemeMode.AUTO_SOLAR,
    val driverSide: DriverSide = DriverSide.LEFT,
    val speedUnit: SpeedUnit = SpeedUnit.KMH,
    val speedLimitKmh: Int = 80,
    val clock24h: Boolean = true,
    val timeZoneId: String = TimeZone.getDefault().id,
    val manualClockOffsetMs: Long = 0L,
    val rootClockSyncEnabled: Boolean = false,
    val overlayBarEnabled: Boolean = true,
    val freeformEmbedEnabled: Boolean = true,
    val lowRamStrictMode: Boolean = false,
    val scvEnabled: Boolean = false,
    val scvSensitivity: Int = 2,
    val dspPresetIndex: Int = 0,
    val pitchZeroOffset: Float = 0f,
    val rollZeroOffset: Float = 0f,
    val odometerKm: Double = 0.0,
    /** True once the driver typed the dashboard odometer; until then km values are only relative. */
    val odometerCalibrated: Boolean = false,
    val savedHomeLat: Double? = null,
    val savedHomeLon: Double? = null,
    val savedWorkLat: Double? = null,
    val savedWorkLon: Double? = null,
    val obdLastMac: String = "",
    val obdSimulationMode: Boolean = false,
    val obdTransportType: ObdTransportType = ObdTransportType.WIFI,
    val obdWifiHost: String = "192.168.0.10",
    val obdWifiPort: Int = 35000,
    val obdBleAddress: String = "",
    val obdProtocolCode: String = "0",
    val fuelType: FuelType = FuelType.GASOLINE,
    val engineDisplacementL: Float = 1.339f,
    val tankCapacityLiters: Float = 47f,
    val fuelPricePerLiter: Float = 6.19f,
    val navVoiceMode: NavVoiceEngineMode = NavVoiceEngineMode.HYBRID_WAZE,
    val navRadarChimeEnabled: Boolean = true,
    val navSpeakStreetNames: Boolean = true,
    /** Speed bumps are shown on the map; spoken only when the driver asks for it. */
    val navAnnounceBumps: Boolean = false,
    val navVoiceMuted: Boolean = false,
    /** Turn-by-turn opens Waze when it is installed (the offline map stays as the fallback). */
    val navUseWaze: Boolean = true,
    val termuxSshPubKey: String = DEFAULT_TERMUX_SSH_PUBKEY,
    val termuxAutoKeepAlive: Boolean = false
) {
    companion object {
        /** Vem de local.properties ou da variavel de ambiente TERMUX_SSH_PUBKEY; vazio = nenhuma chave e autorizada. */
        val DEFAULT_TERMUX_SSH_PUBKEY: String = BuildConfig.TERMUX_SSH_PUBKEY
    }
}

@Singleton
class CentralisPreferences @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private object Keys {
        val RADIO_PKG = stringPreferencesKey("slot_radio_pkg")
        val MUSIC_PKG = stringPreferencesKey("slot_music_pkg")
        val VIDEO_PRIMARY_PKG = stringPreferencesKey("slot_video_primary_pkg")
        val VIDEO_PINNED_PKGS = stringPreferencesKey("slot_video_pinned_pkgs")
        val NAV_PKG = stringPreferencesKey("slot_nav_pkg")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DRIVER_SIDE = stringPreferencesKey("driver_side")
        val SPEED_UNIT = stringPreferencesKey("speed_unit")
        val SPEED_LIMIT_KMH = intPreferencesKey("speed_limit_kmh")
        val CLOCK_24H = booleanPreferencesKey("clock_24h")
        val TIMEZONE_ID = stringPreferencesKey("timezone_id")
        val MANUAL_CLOCK_OFFSET_MS = longPreferencesKey("manual_clock_offset_ms")
        val ROOT_CLOCK_SYNC = booleanPreferencesKey("root_clock_sync")
        val OVERLAY_BAR_ENABLED = booleanPreferencesKey("overlay_bar_enabled")
        val FREEFORM_EMBED_ENABLED = booleanPreferencesKey("freeform_embed_enabled")
        val LOW_RAM_STRICT = booleanPreferencesKey("low_ram_strict")
        val SCV_ENABLED = booleanPreferencesKey("scv_enabled")
        val SCV_SENSITIVITY = intPreferencesKey("scv_sensitivity")
        val DSP_PRESET = intPreferencesKey("dsp_preset")
        val PITCH_ZERO = floatPreferencesKey("pitch_zero")
        val ROLL_ZERO = floatPreferencesKey("roll_zero")
        val ODOMETER_KM = doublePreferencesKey("odometer_km")
        val ODOMETER_CALIBRATED = booleanPreferencesKey("odometer_calibrated")
        val HOME_LAT = doublePreferencesKey("home_lat")
        val HOME_LON = doublePreferencesKey("home_lon")
        val WORK_LAT = doublePreferencesKey("work_lat")
        val WORK_LON = doublePreferencesKey("work_lon")
        val OBD_MAC = stringPreferencesKey("obd_last_mac")
        val OBD_SIM = booleanPreferencesKey("obd_sim")
        val OBD_TRANSPORT = stringPreferencesKey("obd_transport_type")
        val OBD_WIFI_HOST = stringPreferencesKey("obd_wifi_host")
        val OBD_WIFI_PORT = intPreferencesKey("obd_wifi_port")
        val OBD_BLE_ADDR = stringPreferencesKey("obd_ble_addr")
        val OBD_PROTO = stringPreferencesKey("obd_protocol_code")
        val FUEL_TYPE = stringPreferencesKey("fuel_type")
        val ENGINE_DISP_L = floatPreferencesKey("engine_displacement_l")
        val TANK_LITERS = floatPreferencesKey("tank_capacity_l")
        val FUEL_PRICE = floatPreferencesKey("fuel_price_brl")
        val NAV_VOICE_MODE = stringPreferencesKey("nav_voice_mode")
        val NAV_RADAR_CHIME = booleanPreferencesKey("nav_radar_chime")
        val NAV_SPEAK_STREET_NAMES = booleanPreferencesKey("nav_speak_street_names")
        val NAV_ANNOUNCE_BUMPS = booleanPreferencesKey("nav_announce_bumps")
        val NAV_VOICE_MUTED = booleanPreferencesKey("nav_voice_muted")
        val NAV_USE_WAZE = booleanPreferencesKey("nav_use_waze")
        val TERMUX_SSH_PUBKEY = stringPreferencesKey("termux_ssh_pubkey")
        val TERMUX_AUTO_KEEP_ALIVE = booleanPreferencesKey("termux_auto_keep_alive")
    }

    val settingsFlow: Flow<CentralisSettings> = context.centralisDataStore.data.map { prefs ->
        CentralisSettings(
            radioPackage = prefs[Keys.RADIO_PKG] ?: InternalSlotIds.RADIO,
            musicPackage = prefs[Keys.MUSIC_PKG]?.takeUnless { it.startsWith("internal://") } ?: InternalSlotIds.NONE,
            videoPrimaryPackage = prefs[Keys.VIDEO_PRIMARY_PKG] ?: InternalSlotIds.NONE,
            videoPinnedPackages = prefs[Keys.VIDEO_PINNED_PKGS]
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?: emptyList(),
            navPackage = prefs[Keys.NAV_PKG] ?: InternalSlotIds.OFFLINE_NAV,
            themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.AUTO_SOLAR,
            driverSide = prefs[Keys.DRIVER_SIDE]?.let { runCatching { DriverSide.valueOf(it) }.getOrNull() }
                ?: DriverSide.LEFT,
            speedUnit = prefs[Keys.SPEED_UNIT]?.let { runCatching { SpeedUnit.valueOf(it) }.getOrNull() }
                ?: SpeedUnit.KMH,
            speedLimitKmh = prefs[Keys.SPEED_LIMIT_KMH] ?: 80,
            clock24h = prefs[Keys.CLOCK_24H] ?: true,
            timeZoneId = prefs[Keys.TIMEZONE_ID] ?: TimeZone.getDefault().id,
            manualClockOffsetMs = prefs[Keys.MANUAL_CLOCK_OFFSET_MS] ?: 0L,
            rootClockSyncEnabled = prefs[Keys.ROOT_CLOCK_SYNC] ?: false,
            overlayBarEnabled = prefs[Keys.OVERLAY_BAR_ENABLED] ?: true,
            freeformEmbedEnabled = prefs[Keys.FREEFORM_EMBED_ENABLED] ?: true,
            lowRamStrictMode = prefs[Keys.LOW_RAM_STRICT] ?: false,
            scvEnabled = prefs[Keys.SCV_ENABLED] ?: false,
            scvSensitivity = prefs[Keys.SCV_SENSITIVITY] ?: 2,
            dspPresetIndex = prefs[Keys.DSP_PRESET] ?: 0,
            pitchZeroOffset = prefs[Keys.PITCH_ZERO] ?: 0f,
            rollZeroOffset = prefs[Keys.ROLL_ZERO] ?: 0f,
            odometerKm = prefs[Keys.ODOMETER_KM] ?: 0.0,
            odometerCalibrated = prefs[Keys.ODOMETER_CALIBRATED] ?: false,
            savedHomeLat = prefs[Keys.HOME_LAT],
            savedHomeLon = prefs[Keys.HOME_LON],
            savedWorkLat = prefs[Keys.WORK_LAT],
            savedWorkLon = prefs[Keys.WORK_LON],
            obdLastMac = prefs[Keys.OBD_MAC] ?: "",
            obdSimulationMode = prefs[Keys.OBD_SIM] ?: false,
            obdTransportType = prefs[Keys.OBD_TRANSPORT]?.let { runCatching { ObdTransportType.valueOf(it) }.getOrNull() }
                ?: ObdTransportType.WIFI,
            obdWifiHost = prefs[Keys.OBD_WIFI_HOST] ?: "192.168.0.10",
            obdWifiPort = prefs[Keys.OBD_WIFI_PORT] ?: 35000,
            obdBleAddress = prefs[Keys.OBD_BLE_ADDR] ?: "",
            obdProtocolCode = prefs[Keys.OBD_PROTO] ?: "0",
            fuelType = prefs[Keys.FUEL_TYPE]?.let { runCatching { FuelType.valueOf(it) }.getOrNull() }
                ?: FuelType.GASOLINE,
            engineDisplacementL = prefs[Keys.ENGINE_DISP_L] ?: 1.339f,
            tankCapacityLiters = prefs[Keys.TANK_LITERS] ?: 47f,
            fuelPricePerLiter = prefs[Keys.FUEL_PRICE] ?: 6.19f,
            navVoiceMode = prefs[Keys.NAV_VOICE_MODE]?.let { raw ->
                if (raw == "NEURAL_RAZO") NavVoiceEngineMode.HYBRID_WAZE
                else runCatching { NavVoiceEngineMode.valueOf(raw) }.getOrNull()
            } ?: NavVoiceEngineMode.HYBRID_WAZE,
            navRadarChimeEnabled = prefs[Keys.NAV_RADAR_CHIME] ?: true,
            navSpeakStreetNames = prefs[Keys.NAV_SPEAK_STREET_NAMES] ?: true,
            navAnnounceBumps = prefs[Keys.NAV_ANNOUNCE_BUMPS] ?: false,
            navVoiceMuted = prefs[Keys.NAV_VOICE_MUTED] ?: false,
            navUseWaze = prefs[Keys.NAV_USE_WAZE] ?: true,
            termuxSshPubKey = prefs[Keys.TERMUX_SSH_PUBKEY]
                ?.takeIf { it.isNotBlank() }
                ?: CentralisSettings.DEFAULT_TERMUX_SSH_PUBKEY,
            termuxAutoKeepAlive = prefs[Keys.TERMUX_AUTO_KEEP_ALIVE] ?: false
        )
    }

    suspend fun setRadioPackage(pkg: String) = edit { it[Keys.RADIO_PKG] = pkg }
    suspend fun setMusicPackage(pkg: String) = edit { it[Keys.MUSIC_PKG] = pkg }
    suspend fun setNavPackage(pkg: String) = edit { it[Keys.NAV_PKG] = pkg }
    suspend fun setVideoPrimaryPackage(pkg: String) = edit { it[Keys.VIDEO_PRIMARY_PKG] = pkg }

    suspend fun toggleVideoPinnedPackage(pkg: String) = edit { prefs ->
        val current = prefs[Keys.VIDEO_PINNED_PKGS]
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toMutableList()
            ?: mutableListOf()
        if (current.contains(pkg)) {
            current.remove(pkg)
        } else {
            if (current.size >= 6) current.removeAt(0)
            current.add(pkg)
        }
        prefs[Keys.VIDEO_PINNED_PKGS] = current.joinToString(",")
        if ((prefs[Keys.VIDEO_PRIMARY_PKG] ?: "").isEmpty() && current.isNotEmpty()) {
            prefs[Keys.VIDEO_PRIMARY_PKG] = current.first()
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) = edit { it[Keys.THEME_MODE] = mode.name }
    suspend fun setDriverSide(side: DriverSide) = edit { it[Keys.DRIVER_SIDE] = side.name }
    suspend fun setSpeedUnit(unit: SpeedUnit) = edit { it[Keys.SPEED_UNIT] = unit.name }
    suspend fun setSpeedLimitKmh(limit: Int) = edit { it[Keys.SPEED_LIMIT_KMH] = limit.coerceIn(20, 240) }
    suspend fun setClock24h(enabled: Boolean) = edit { it[Keys.CLOCK_24H] = enabled }
    suspend fun setTimeZoneId(tzId: String) = edit { it[Keys.TIMEZONE_ID] = tzId }
    suspend fun setManualClockOffsetMs(offsetMs: Long) = edit { it[Keys.MANUAL_CLOCK_OFFSET_MS] = offsetMs }
    suspend fun setRootClockSyncEnabled(enabled: Boolean) = edit { it[Keys.ROOT_CLOCK_SYNC] = enabled }
    suspend fun setOverlayBarEnabled(enabled: Boolean) = edit { it[Keys.OVERLAY_BAR_ENABLED] = enabled }
    suspend fun setFreeformEmbedEnabled(enabled: Boolean) = edit { it[Keys.FREEFORM_EMBED_ENABLED] = enabled }
    suspend fun setLowRamStrictMode(enabled: Boolean) = edit { it[Keys.LOW_RAM_STRICT] = enabled }
    suspend fun setScvEnabled(enabled: Boolean) = edit { it[Keys.SCV_ENABLED] = enabled }
    suspend fun setScvSensitivity(level: Int) = edit { it[Keys.SCV_SENSITIVITY] = level.coerceIn(1, 3) }
    suspend fun setDspPresetIndex(idx: Int) = edit { it[Keys.DSP_PRESET] = idx }
    suspend fun setInclinometerZero(pitch: Float, roll: Float) = edit {
        it[Keys.PITCH_ZERO] = pitch
        it[Keys.ROLL_ZERO] = roll
    }
    suspend fun setOdometerKm(km: Double) = edit { it[Keys.ODOMETER_KM] = km.coerceAtLeast(0.0) }
    suspend fun calibrateOdometer(km: Double) = edit {
        it[Keys.ODOMETER_KM] = km.coerceAtLeast(0.0)
        it[Keys.ODOMETER_CALIBRATED] = true
    }
    suspend fun setSavedHome(lat: Double, lon: Double) = edit {
        it[Keys.HOME_LAT] = lat
        it[Keys.HOME_LON] = lon
    }
    suspend fun setSavedWork(lat: Double, lon: Double) = edit {
        it[Keys.WORK_LAT] = lat
        it[Keys.WORK_LON] = lon
    }
    suspend fun setObdLastMac(mac: String) = edit { it[Keys.OBD_MAC] = mac }
    suspend fun setObdSimulationMode(enabled: Boolean) = edit { it[Keys.OBD_SIM] = enabled }
    suspend fun setObdTransportType(type: ObdTransportType) = edit { it[Keys.OBD_TRANSPORT] = type.name }
    suspend fun setObdWifiEndpoint(host: String, port: Int) = edit {
        it[Keys.OBD_WIFI_HOST] = host.trim().ifBlank { "192.168.0.10" }
        it[Keys.OBD_WIFI_PORT] = port.coerceIn(1, 65535)
    }
    suspend fun setObdBleAddress(addr: String) = edit { it[Keys.OBD_BLE_ADDR] = addr }
    suspend fun setObdProtocolCode(code: String) = edit { it[Keys.OBD_PROTO] = code }
    suspend fun setFuelType(type: FuelType) = edit { it[Keys.FUEL_TYPE] = type.name }
    suspend fun setEngineDisplacementL(liters: Float) = edit { it[Keys.ENGINE_DISP_L] = liters.coerceIn(0.6f, 8.0f) }
    suspend fun setTankCapacityLiters(liters: Float) = edit { it[Keys.TANK_LITERS] = liters.coerceIn(15f, 200f) }
    suspend fun setFuelPricePerLiter(price: Float) = edit { it[Keys.FUEL_PRICE] = price.coerceIn(1f, 30f) }
    suspend fun setNavVoiceMode(mode: NavVoiceEngineMode) = edit { it[Keys.NAV_VOICE_MODE] = mode.name }
    suspend fun setNavRadarChimeEnabled(enabled: Boolean) = edit { it[Keys.NAV_RADAR_CHIME] = enabled }
    suspend fun setNavSpeakStreetNames(enabled: Boolean) = edit { it[Keys.NAV_SPEAK_STREET_NAMES] = enabled }
    suspend fun setNavAnnounceBumps(enabled: Boolean) = edit { it[Keys.NAV_ANNOUNCE_BUMPS] = enabled }
    suspend fun setNavVoiceMuted(muted: Boolean) = edit { it[Keys.NAV_VOICE_MUTED] = muted }
    suspend fun setNavUseWaze(enabled: Boolean) = edit { it[Keys.NAV_USE_WAZE] = enabled }
    suspend fun setTermuxSshPubKey(key: String) = edit {
        it[Keys.TERMUX_SSH_PUBKEY] = key.trim().ifBlank { CentralisSettings.DEFAULT_TERMUX_SSH_PUBKEY }
    }
    suspend fun setTermuxAutoKeepAlive(enabled: Boolean) = edit {
        it[Keys.TERMUX_AUTO_KEEP_ALIVE] = enabled
    }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.centralisDataStore.edit(block)
    }
}
