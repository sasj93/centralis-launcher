package com.centralis.launcher.core.telemetry

import android.annotation.SuppressLint
import android.content.Context
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.OnNmeaMessageListener
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.centralis.launcher.core.clock.OfflineClockEngine
import com.centralis.launcher.core.prefs.CentralisPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

enum class SpeedAlertLevel { NORMAL, WARNING, OVERSPEED }

enum class SpeedSource(val label: String) {
    ECU_CAN("ECU OBD-II"),
    GNSS_GPS("GNSS GPS"),
    NONE("Aguardando GPS")
}

data class TripData(
    val distanceKm: Double = 0.0,
    val movingSeconds: Long = 0L,
    val idleSeconds: Long = 0L,
    val maxSpeedKmh: Float = 0f,
    val avgConsumptionKmL: Float = 11.4f
) {
    val avgSpeedKmh: Float
        get() = if (movingSeconds > 0) {
            ((distanceKm / (movingSeconds / 3600.0))).toFloat()
        } else 0f
}

data class TelemetryState(
    val speedKmh: Float = 0f,
    val rawGpsSpeedKmh: Float = 0f,
    val obdSpeedKmh: Float? = null,
    val speedSource: SpeedSource = SpeedSource.NONE,
    val bearingDeg: Float = 0f,
    val cardinalDirection: String = "N",
    val altitudeMeters: Double = 0.0,
    val accuracyMeters: Float = 0f,
    val latitude: Double = com.centralis.launcher.core.OwnerDefaults.LATITUDE,
    val longitude: Double = com.centralis.launcher.core.OwnerDefaults.LONGITUDE,
    val hasGpsFix: Boolean = false,
    val satellitesUsed: Int = 0,
    val satellitesTotal: Int = 0,
    val speedAlertLevel: SpeedAlertLevel = SpeedAlertLevel.NORMAL,
    val speedLimitKmh: Int = 80,
    val tripA: TripData = TripData(),
    val tripB: TripData = TripData(),
    val odometerKm: Double = 0.0,
    /** False until the driver types the dashboard odometer once (maintenance depends on it). */
    val odometerCalibrated: Boolean = false,
    /** Where the last odometer increment came from: the ECU wheel-speed sensor or GPS. */
    val odometerSource: SpeedSource = SpeedSource.NONE
)

/**
 * Pure math helpers for GPS speed smoothing, stationary clamp, Haversine distance,
 * and compass cardinal direction — exposed for unit tests.
 */
object TelemetryMath {
    private val CARDINALS = arrayOf("N", "NE", "L", "SE", "S", "SO", "O", "NO")

    fun smoothSpeedKmh(previousKmh: Float, newRawKmh: Float, alpha: Float = 0.35f): Float {
        val clamped = if (newRawKmh < 2.5f) 0f else newRawKmh.coerceAtLeast(0f)
        if (clamped == 0f && previousKmh < 4.0f) return 0f
        val smoothed = previousKmh + alpha * (clamped - previousKmh)
        return if (smoothed < 1.2f) 0f else smoothed
    }

    /**
     * Maximum real-time speedometer response:
     * - ECU CAN bus (`010D`) has zero artificial EMA lag (direct hardware reading).
     * - GNSS speed uses a fast 0.72–0.85 responsiveness factor with <2.3 km/h stationary noise clamp.
     */
    fun realtimeSpeedKmh(previousKmh: Float, newRawKmh: Float, isFromEcu: Boolean): Float {
        if (isFromEcu) {
            return newRawKmh.coerceAtLeast(0f)
        }
        val clamped = if (newRawKmh < 2.3f) 0f else newRawKmh.coerceAtLeast(0f)
        if (clamped == 0f && previousKmh < 3.5f) return 0f
        val delta = abs(clamped - previousKmh)
        val alpha = if (delta >= 6f) 0.85f else 0.72f
        val filtered = previousKmh + alpha * (clamped - previousKmh)
        return if (filtered < 1.2f) 0f else filtered
    }

    fun evaluateSpeedAlert(speedKmh: Float, limitKmh: Int): SpeedAlertLevel {
        return when {
            speedKmh > limitKmh + 5f -> SpeedAlertLevel.OVERSPEED
            speedKmh >= limitKmh - 3f -> SpeedAlertLevel.WARNING
            else -> SpeedAlertLevel.NORMAL
        }
    }

    fun bearingToCardinal(bearingDeg: Float): String {
        val norm = ((bearingDeg % 360f) + 360f) % 360f
        val idx = ((norm + 22.5f) / 45f).toInt() % 8
        return CARDINALS[idx]
    }

    fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return r * c
    }
}

private const val UI_PUBLISH_MS = 250L

@Singleton
class TelemetryEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val clockEngine: OfflineClockEngine,
    private val preferences: CentralisPreferences
) {
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 0–60 / 0–100 timer fed by the ECU speed. */
    val performance = PerformanceTimer(context)

    private val _state = MutableStateFlow(TelemetryState())
    /** Full telemetry for the UI, published at most ~4x/s for ECU speed samples (cheap to observe). */
    val state: StateFlow<TelemetryState> = _state.asStateFlow()

    /**
     * Speed at the full sensor rate (every ECU sample, ~10-15/s). Gauges read it in the draw phase
     * so the needle is real time without recomposing whole screens.
     */
    private val _liveSpeed = MutableStateFlow(0f)
    val liveSpeedKmh: StateFlow<Float> = _liveSpeed.asStateFlow()
    @Volatile private var lastUiPublishMs = 0L

    @Volatile private var listening = false
    @Volatile private var lastFixLocation: Location? = null
    @Volatile private var lastTickElapsedMs: Long = SystemClock.elapsedRealtime()
    @Volatile private var lastGpsFixElapsedMs: Long = 0L
    @Volatile private var speedLimitKmh: Int = 80
    @Volatile private var baseOdometerKm: Double = 0.0
    @Volatile private var accumulatedOdoDeltaKm: Double = 0.0
    @Volatile private var odometerLoaded = false
    @Volatile private var lastObdSampleMs: Long = 0L
    @Volatile private var lastObdSampleKmh: Float = 0f
    @Volatile private var obdSpeedOverride: Float? = null
    @Volatile private var obdSpeedLastUpdatedMs: Long = 0L

    init {
        scope.launch {
            preferences.settingsFlow.collect { s ->
                speedLimitKmh = s.speedLimitKmh
                // Only the first emission seeds the odometer: later emissions are our own writes
                // (or stale copies of them) and would roll back distance driven since.
                if (!odometerLoaded) {
                    baseOdometerKm = s.odometerKm
                    odometerLoaded = true
                }
                _state.update {
                    it.copy(
                        speedLimitKmh = s.speedLimitKmh,
                        odometerKm = baseOdometerKm + accumulatedOdoDeltaKm,
                        odometerCalibrated = s.odometerCalibrated,
                        speedAlertLevel = TelemetryMath.evaluateSpeedAlert(it.speedKmh, s.speedLimitKmh)
                    )
                }
            }
        }
    }

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            handleLocation(location)
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    private val nmeaListener = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
        OnNmeaMessageListener { message, _ ->
            clockEngine.onNmeaSentence(message)
        }
    } else null

    private val gnssCallback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
        object : GnssStatus.Callback() {
            override fun onSatelliteStatusChanged(status: GnssStatus) {
                var used = 0
                val total = status.satelliteCount
                for (i in 0 until total) {
                    if (status.usedInFix(i)) used++
                }
                _state.update { it.copy(satellitesUsed = used, satellitesTotal = total) }
            }
        }
    } else null

    @SuppressLint("MissingPermission")
    fun startIfPermitted() {
        val lm = locationManager ?: return
        if (listening) return
        val hasPerm = context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!hasPerm) return

        listening = true
        lastTickElapsedMs = SystemClock.elapsedRealtime()
        runCatching {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    100L,
                    0f,
                    locationListener,
                    Looper.getMainLooper()
                )
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    2000L,
                    5f,
                    locationListener,
                    Looper.getMainLooper()
                )
            }
            lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let(::handleLocation)
                ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)?.let(::handleLocation)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                nmeaListener?.let { lm.addNmeaListener(it, mainHandler) }
                gnssCallback?.let { lm.registerGnssStatusCallback(it, mainHandler) }
            }
        }
    }

    fun stop() {
        val lm = locationManager ?: return
        if (!listening) return
        listening = false
        runCatching {
            lm.removeUpdates(locationListener)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                nmeaListener?.let { lm.removeNmeaListener(it) }
                gnssCallback?.let { lm.unregisterGnssStatusCallback(it) }
            }
        }
        persistOdometerIfNeeded()
    }

    /**
     * The driver typed the number shown on the instrument cluster. From here on the value only
     * moves with distance actually driven.
     */
    fun calibrateOdometer(km: Double) {
        val clean = km.coerceIn(0.0, 2_000_000.0)
        // The typed value starts a new tie to the ECU counter at the next reading.
        odoAnchor = null; odoAnchorLoaded = true; lastCounterKm = null
        anchorPrefs.edit().clear().apply()
        accumulatedOdoDeltaKm = 0.0
        baseOdometerKm = clean
        odometerLoaded = true
        _state.update { it.copy(odometerKm = clean, odometerCalibrated = true) }
        scope.launch { preferences.calibrateOdometer((clean * 10.0).roundToInt() / 10.0) }
    }

    private val anchorPrefs by lazy { context.getSharedPreferences("odo_anchor", Context.MODE_PRIVATE) }
    private var odoAnchor: OdometerAnchor? = null
    private var odoAnchorLoaded = false
    private var lastCounterKm: Int? = null
    private var lastCounterAtMs = 0L

    /**
     * The ECU's own distance counter (PID 31), read every few seconds. It keeps counting while the
     * head unit is off or the scanner is reconnecting, so the odometer is held to it.
     */
    fun onEcuDistanceCounter(counterKm: Int) {
        if (!odometerLoaded || !_state.value.odometerCalibrated) return
        if (!odoAnchorLoaded) {
            odoAnchorLoaded = true
            if (anchorPrefs.contains("counter")) odoAnchor = OdometerAnchor(
                java.lang.Double.longBitsToDouble(anchorPrefs.getLong("odo", 0L)),
                anchorPrefs.getInt("counter", 0), anchorPrefs.getBoolean("exact", false)
            )
        }
        val now = SystemClock.elapsedRealtime()
        val before = odoAnchor
        val current = baseOdometerKm + accumulatedOdoDeltaKm
        val step = OdometerAnchor.step(current, before, lastCounterKm.takeIf { now - lastCounterAtMs < 20_000L }, counterKm)
        lastCounterKm = counterKm; lastCounterAtMs = now
        val anchor = step.anchor
        if (anchor != null && anchor != before) {
            odoAnchor = anchor
            anchorPrefs.edit().putLong("odo", java.lang.Double.doubleToRawLongBits(anchor.odoKm))
                .putInt("counter", anchor.counterKm).putBoolean("exact", anchor.exact).apply()
        }
        val diff = step.odoKm - current
        if (abs(diff) < 0.001) return
        android.util.Log.i("CentralisOdo", "hodometro corrigido em %.2f km pelo contador da ECU (%d km)".format(java.util.Locale.US, diff, counterKm))
        baseOdometerKm += diff
        val total = baseOdometerKm + accumulatedOdoDeltaKm
        _state.update { it.copy(odometerKm = total) }
        scope.launch { preferences.setOdometerKm((total * 10.0).roundToInt() / 10.0) }
    }

    fun updateObdSpeed(ecuSpeedKmh: Float?) {
        obdSpeedOverride = ecuSpeedKmh
        if (ecuSpeedKmh != null) {
            val now = SystemClock.elapsedRealtime()
            obdSpeedLastUpdatedMs = now
            performance.onSpeed(ecuSpeedKmh, now)
            // Integrate the ECU vehicle speed (same VSS signal that drives the cluster odometer).
            // Trapezoid between consecutive samples; gaps over 2 s (reconnects) are not bridged.
            val dtMs = now - lastObdSampleMs
            val ecuKm = if (lastObdSampleMs > 0L && dtMs in 1L..2_000L) {
                ((lastObdSampleKmh + ecuSpeedKmh) / 2.0) * (dtMs / 3_600_000.0)
            } else 0.0
            lastObdSampleMs = now
            lastObdSampleKmh = ecuSpeedKmh
            if (ecuKm > 0.0) addDistance(ecuKm, SpeedSource.ECU_CAN, publish = false)
            _liveSpeed.value = ecuSpeedKmh.coerceAtLeast(0f)
            // The heavy state (many screens observe it) only needs ~4 updates/s; the gauges use
            // liveSpeedKmh. Always publish when crossing stopped/moving so logic sees it at once.
            val crossedStop = (ecuSpeedKmh < 3f) != (_state.value.speedKmh < 3f)
            if (!crossedStop && now - lastUiPublishMs < UI_PUBLISH_MS) return
            lastUiPublishMs = now
            flushDistance()
            _state.update { current ->
                val instantSpeed = TelemetryMath.realtimeSpeedKmh(current.speedKmh, ecuSpeedKmh, isFromEcu = true)
                current.copy(
                    speedKmh = instantSpeed,
                    obdSpeedKmh = ecuSpeedKmh,
                    speedSource = SpeedSource.ECU_CAN,
                    speedAlertLevel = TelemetryMath.evaluateSpeedAlert(instantSpeed, speedLimitKmh),
                    odometerKm = baseOdometerKm + accumulatedOdoDeltaKm
                )
            }
        } else {
            obdSpeedLastUpdatedMs = 0L
            lastObdSampleMs = 0L
            lastCounterKm = null
            _state.update { current ->
                current.copy(
                    obdSpeedKmh = null,
                    speedSource = if (current.hasGpsFix) SpeedSource.GNSS_GPS else SpeedSource.NONE
                )
            }
        }
    }

    fun resetTripA() {
        _state.update { it.copy(tripA = TripData()) }
    }

    fun resetTripB() {
        _state.update { it.copy(tripB = TripData()) }
    }

    private fun handleLocation(location: Location) {
        val nowElapsed = SystemClock.elapsedRealtime()
        val isGpsProvider = location.provider == LocationManager.GPS_PROVIDER
        if (isGpsProvider) {
            lastGpsFixElapsedMs = nowElapsed
        } else if (lastGpsFixElapsedMs > 0L && (nowElapsed - lastGpsFixElapsedMs) <= 6_000L) {
            // Never let low-accuracy / zero-speed NETWORK_PROVIDER fixes clobber live GNSS speed or heading!
            return
        }

        clockEngine.updateCoordinates(location.latitude, location.longitude)
        if (isGpsProvider) {
            clockEngine.onLocationTimestamp(location.time)
        }

        val deltaSec = ((nowElapsed - lastTickElapsedMs) / 1000L).coerceIn(0L, 10L)
        lastTickElapsedMs = nowElapsed

        val rawGpsSpeedKmh = if (location.hasSpeed()) location.speed * 3.6f else 0f
        val ecuFresh = obdSpeedOverride != null && (nowElapsed - obdSpeedLastUpdatedMs) <= 1_500L
        if (!ecuFresh && obdSpeedOverride != null) {
            obdSpeedOverride = null
        }
        val activeEcuSpeed = if (ecuFresh) obdSpeedOverride else null
        val sourceSpeed = activeEcuSpeed ?: rawGpsSpeedKmh
        val fromEcu = activeEcuSpeed != null

        val prevLoc = lastFixLocation
        var deltaKm = 0.0
        if (prevLoc != null && location.accuracy <= 60f) {
            val d = TelemetryMath.haversineKm(
                prevLoc.latitude,
                prevLoc.longitude,
                location.latitude,
                location.longitude
            )
            // Guard against GPS teleport/jitter spikes
            if (d in 0.003..1.5) {
                deltaKm = d
            }
        }
        lastFixLocation = location

        // With a live ECU speed the distance is already counted in updateObdSpeed();
        // GPS only fills in when the scanner is absent.
        if (fromEcu) deltaKm = 0.0
        if (deltaKm > 0.0) addDistance(deltaKm, SpeedSource.GNSS_GPS)

        _state.update { cur ->
            val nextSpeed = TelemetryMath.realtimeSpeedKmh(cur.speedKmh, sourceSpeed, isFromEcu = fromEcu)
            val bearing = if (location.hasBearing() && nextSpeed >= 3f) location.bearing else cur.bearingDeg
            val isMoving = nextSpeed >= 3f

            fun updateTrip(t: TripData): TripData = t.copy(
                movingSeconds = t.movingSeconds + if (isMoving) deltaSec else 0L,
                idleSeconds = t.idleSeconds + if (!isMoving) deltaSec else 0L,
                maxSpeedKmh = maxOf(t.maxSpeedKmh, nextSpeed)
            )

            cur.copy(
                speedKmh = nextSpeed,
                rawGpsSpeedKmh = rawGpsSpeedKmh,
                obdSpeedKmh = activeEcuSpeed,
                speedSource = if (fromEcu) SpeedSource.ECU_CAN else SpeedSource.GNSS_GPS,
                bearingDeg = bearing,
                cardinalDirection = TelemetryMath.bearingToCardinal(bearing),
                altitudeMeters = if (location.hasAltitude()) location.altitude else cur.altitudeMeters,
                accuracyMeters = if (location.hasAccuracy()) location.accuracy else cur.accuracyMeters,
                latitude = location.latitude,
                longitude = location.longitude,
                hasGpsFix = true,
                speedAlertLevel = TelemetryMath.evaluateSpeedAlert(nextSpeed, speedLimitKmh),
                tripA = updateTrip(cur.tripA),
                tripB = updateTrip(cur.tripB)
            )
        }
        if (!fromEcu) _liveSpeed.value = _state.value.speedKmh
    }

    private fun addDistance(km: Double, source: SpeedSource, publish: Boolean = true) {
        accumulatedOdoDeltaKm += km
        tripKmPending += km
        lastOdoSource = source
        if (accumulatedOdoDeltaKm >= 0.2) persistOdometerIfNeeded()
        if (!publish) return
        flushDistance()
    }

    @Volatile private var tripKmPending = 0.0
    @Volatile private var lastOdoSource = SpeedSource.NONE

    /** Applies pending trip distance to the published state (batched with the speed publication). */
    private fun flushDistance() {
        val km = tripKmPending
        tripKmPending = 0.0
        val source = lastOdoSource
        _state.update {
            it.copy(
                odometerKm = baseOdometerKm + accumulatedOdoDeltaKm,
                odometerSource = source,
                tripA = it.tripA.copy(distanceKm = it.tripA.distanceKm + km),
                tripB = it.tripB.copy(distanceKm = it.tripB.distanceKm + km)
            )
        }
        if (accumulatedOdoDeltaKm >= 0.2) persistOdometerIfNeeded()
    }

    private fun persistOdometerIfNeeded() {
        val delta = accumulatedOdoDeltaKm
        if (delta <= 0.0) return
        val newTotal = baseOdometerKm + delta
        baseOdometerKm = newTotal
        accumulatedOdoDeltaKm = 0.0
        scope.launch {
            preferences.setOdometerKm((newTotal * 10.0).roundToInt() / 10.0)
        }
    }
}
