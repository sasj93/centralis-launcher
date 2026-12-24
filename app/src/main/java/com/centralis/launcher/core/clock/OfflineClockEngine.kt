package com.centralis.launcher.core.clock

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.inject.Inject
import javax.inject.Singleton

enum class ClockSyncSource(val label: String) {
    GNSS_NMEA("GPS Atômico"),
    GPS_FIX("GPS Fix"),
    RTC_LOCAL("Relógio Local"),
    OFFLINE_ANCHOR("Âncora Offline"),
    MANUAL("Ajuste Manual")
}

data class ClockState(
    val epochMillis: Long = System.currentTimeMillis(),
    val timeText: String = "--:--",
    val secondsText: String = "00",
    val amPmText: String = "",
    val dateText: String = "",
    val timeZoneId: String = TimeZone.getDefault().id,
    val syncSource: ClockSyncSource = ClockSyncSource.RTC_LOCAL,
    val lastGpsSyncAgeSec: Long? = null,
    val isDaylightBySolar: Boolean = true
)

/**
 * Pure parser for NMEA-0183 UTC sentences ($GPRMC / $GNRMC / $GPZDA / $GNZDA).
 * Kept completely Android-free for fast unit testing.
 */
object NmeaUtcParser {

    fun parseNmeaToUtcMillis(sentence: String): Long? {
        val clean = sentence.trim().substringBefore('*')
        if (!clean.startsWith("$")) return null
        val fields = clean.split(',')
        if (fields.isEmpty()) return null
        val header = fields[0].uppercase(Locale.US)

        return when {
            header.endsWith("RMC") -> parseRmc(fields)
            header.endsWith("ZDA") -> parseZda(fields)
            else -> null
        }
    }

    private fun parseRmc(fields: List<String>): Long? {
        // $GPRMC,hhmmss.ss,A,lat,N,lon,E,spd,cog,ddmmyy,...
        if (fields.size < 10) return null
        val status = fields[2].trim()
        if (status != "A") return null

        val timeStr = fields[1].trim()
        val dateStr = fields[9].trim()
        if (timeStr.length < 6 || dateStr.length != 6) return null

        val hh = timeStr.substring(0, 2).toIntOrNull() ?: return null
        val mm = timeStr.substring(2, 4).toIntOrNull() ?: return null
        val ss = timeStr.substring(4, 6).toIntOrNull() ?: return null

        val day = dateStr.substring(0, 2).toIntOrNull() ?: return null
        val month = dateStr.substring(2, 4).toIntOrNull() ?: return null
        val year2 = dateStr.substring(4, 6).toIntOrNull() ?: return null
        val fullYear = if (year2 >= 80) 1900 + year2 else 2000 + year2

        return buildUtcMillis(fullYear, month, day, hh, mm, ss)
    }

    private fun parseZda(fields: List<String>): Long? {
        // $GPZDA,hhmmss.ss,dd,mm,yyyy,xx,yy
        if (fields.size < 5) return null
        val timeStr = fields[1].trim()
        if (timeStr.length < 6) return null

        val hh = timeStr.substring(0, 2).toIntOrNull() ?: return null
        val mm = timeStr.substring(2, 4).toIntOrNull() ?: return null
        val ss = timeStr.substring(4, 6).toIntOrNull() ?: return null
        val day = fields[2].trim().toIntOrNull() ?: return null
        val month = fields[3].trim().toIntOrNull() ?: return null
        val year = fields[4].trim().toIntOrNull() ?: return null

        return buildUtcMillis(year, month, day, hh, mm, ss)
    }

    private fun buildUtcMillis(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        second: Int
    ): Long? {
        if (year !in 2020..2099 || month !in 1..12 || day !in 1..31) return null
        if (hour !in 0..23 || minute !in 0..59 || second !in 0..59) return null

        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            isLenient = false
            clear()
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, second)
            set(Calendar.MILLISECOND, 0)
        }
        return runCatching { cal.timeInMillis }.getOrNull()
    }
}

/**
 * 4-Layer Offline Clock Engine:
 * 1) GNSS NMEA ($GPRMC / $GNRMC / $GPZDA)
 * 2) GPS Location.time fallback
 * 3) Monotonic elapsedRealtime + persisted anchor when head-unit RTC resets on cold boot
 * 4) Optional root system clock write (never required)
 */
@Singleton
class OfflineClockEngine @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val PREFS_NAME = "centralis_clock_anchor"
        private const val KEY_ANCHOR_UTC = "anchor_utc_ms"
        private const val KEY_ANCHOR_ELAPSED = "anchor_elapsed_ms"
        private const val KEY_ANCHOR_BOOT_COUNT = "anchor_boot_count"
        // Jan 1, 2025 00:00:00 UTC — anything older indicates a dead/reset head-unit RTC battery
        private const val MIN_VALID_EPOCH_MS = 1735689600000L
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile private var baseUtcOffsetMs: Long? = null
    @Volatile private var syncSource: ClockSyncSource = ClockSyncSource.RTC_LOCAL
    @Volatile private var lastGpsSyncElapsedMs: Long? = null
    @Volatile private var manualOffsetMs: Long = 0L
    @Volatile private var use24h: Boolean = true
    @Volatile private var selectedTzId: String = TimeZone.getDefault().id
    @Volatile private var rootSyncEnabled: Boolean = false
    @Volatile private var hasWrittenRootTimeThisSession: Boolean = false
    @Volatile private var lastLat: Double = com.centralis.launcher.core.OwnerDefaults.LATITUDE
    @Volatile private var lastLon: Double = com.centralis.launcher.core.OwnerDefaults.LONGITUDE

    private var tickerJob: Job? = null

    private val _clockState = MutableStateFlow(ClockState())
    val clockState: StateFlow<ClockState> = _clockState.asStateFlow()

    init {
        restoreAnchorOrRtc()
        startTicker()
    }

    private fun restoreAnchorOrRtc() {
        val sysNow = System.currentTimeMillis()
        val elapsedNow = SystemClock.elapsedRealtime()
        val bootCount = readBootCount()

        val savedUtc = prefs.getLong(KEY_ANCHOR_UTC, 0L)
        val savedElapsed = prefs.getLong(KEY_ANCHOR_ELAPSED, 0L)
        val savedBootCount = prefs.getInt(KEY_ANCHOR_BOOT_COUNT, -1)

        if (sysNow >= MIN_VALID_EPOCH_MS) {
            baseUtcOffsetMs = sysNow - elapsedNow
            syncSource = ClockSyncSource.RTC_LOCAL
            persistAnchor(sysNow, elapsedNow, bootCount)
        } else if (savedUtc >= MIN_VALID_EPOCH_MS) {
            // Invalid RTC (e.g. 1970/2015 after battery disconnect): recover via anchor
            val recoveredUtc = if (savedBootCount == bootCount && elapsedNow >= savedElapsed) {
                savedUtc + (elapsedNow - savedElapsed)
            } else {
                savedUtc + 60_000L
            }
            baseUtcOffsetMs = recoveredUtc - elapsedNow
            syncSource = ClockSyncSource.OFFLINE_ANCHOR
        } else {
            baseUtcOffsetMs = sysNow - elapsedNow
            syncSource = ClockSyncSource.RTC_LOCAL
        }
    }

    fun applyPreferences(
        use24h: Boolean,
        timeZoneId: String,
        manualOffsetMs: Long,
        rootClockSyncEnabled: Boolean
    ) {
        this.use24h = use24h
        this.selectedTzId = timeZoneId.ifBlank { TimeZone.getDefault().id }
        this.manualOffsetMs = manualOffsetMs
        this.rootSyncEnabled = rootClockSyncEnabled
        publishNow()
    }

    fun updateCoordinates(lat: Double, lon: Double) {
        lastLat = lat
        lastLon = lon
    }

    fun onNmeaSentence(sentence: String) {
        val utcMs = NmeaUtcParser.parseNmeaToUtcMillis(sentence) ?: return
        applyGpsUtc(utcMs, ClockSyncSource.GNSS_NMEA)
    }

    fun onLocationTimestamp(locationTimeMs: Long) {
        if (locationTimeMs < MIN_VALID_EPOCH_MS) return
        // Prefer NMEA if we already received a fresh NMEA pulse within 10s
        val last = lastGpsSyncElapsedMs
        val nowElapsed = SystemClock.elapsedRealtime()
        if (syncSource == ClockSyncSource.GNSS_NMEA && last != null && (nowElapsed - last) < 10_000L) {
            return
        }
        applyGpsUtc(locationTimeMs, ClockSyncSource.GPS_FIX)
    }

    private fun applyGpsUtc(utcMs: Long, source: ClockSyncSource) {
        val elapsedNow = SystemClock.elapsedRealtime()
        baseUtcOffsetMs = utcMs - elapsedNow
        syncSource = source
        lastGpsSyncElapsedMs = elapsedNow
        persistAnchor(utcMs, elapsedNow, readBootCount())

        if (rootSyncEnabled && !hasWrittenRootTimeThisSession) {
            hasWrittenRootTimeThisSession = true
            attemptRootClockWrite(utcMs)
        }
    }

    private fun attemptRootClockWrite(utcMs: Long) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                val fmt = SimpleDateFormat("MMddHHmmyyyy.ss", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val formatted = fmt.format(Date(utcMs))
                val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", "date -u $formatted"))
                proc.waitFor()
            }
        }
    }

    private fun persistAnchor(utcMs: Long, elapsedMs: Long, bootCount: Int) {
        prefs.edit()
            .putLong(KEY_ANCHOR_UTC, utcMs)
            .putLong(KEY_ANCHOR_ELAPSED, elapsedMs)
            .putInt(KEY_ANCHOR_BOOT_COUNT, bootCount)
            .apply()
    }

    private fun readBootCount(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching {
                Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
            }.getOrDefault(0)
        } else 0
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                publishNow()
                val now = System.currentTimeMillis()
                val waitMs = (1000L - (now % 1000L)).coerceIn(150L, 1000L)
                delay(waitMs)
            }
        }
    }

    private fun publishNow() {
        val elapsedNow = SystemClock.elapsedRealtime()
        val baseOffset = baseUtcOffsetMs ?: (System.currentTimeMillis() - elapsedNow)
        val effectiveUtc = elapsedNow + baseOffset + manualOffsetMs

        val tz = TimeZone.getTimeZone(selectedTzId)
        val locale = Locale("pt", "BR")
        val timeFmt = SimpleDateFormat(if (use24h) "HH:mm" else "hh:mm", locale).apply { timeZone = tz }
        val secFmt = SimpleDateFormat("ss", locale).apply { timeZone = tz }
        val amPmFmt = SimpleDateFormat("a", locale).apply { timeZone = tz }
        val dateFmt = SimpleDateFormat("EEE, dd MMM", locale).apply { timeZone = tz }

        val dateObj = Date(effectiveUtc)
        val effectiveSource = if (manualOffsetMs != 0L) ClockSyncSource.MANUAL else syncSource
        val syncAgeSec = lastGpsSyncElapsedMs?.let { ((elapsedNow - it) / 1000L).coerceAtLeast(0L) }
        val solar = SolarCalculator.computeSolarWindow(lastLat, lastLon, effectiveUtc, tz)

        _clockState.value = ClockState(
            epochMillis = effectiveUtc,
            timeText = timeFmt.format(dateObj),
            secondsText = secFmt.format(dateObj),
            amPmText = if (use24h) "" else amPmFmt.format(dateObj).uppercase(locale),
            dateText = dateFmt.format(dateObj).replace(".", ""),
            timeZoneId = tz.id,
            syncSource = effectiveSource,
            lastGpsSyncAgeSec = syncAgeSec,
            isDaylightBySolar = solar.isDaylight
        )
    }
}
