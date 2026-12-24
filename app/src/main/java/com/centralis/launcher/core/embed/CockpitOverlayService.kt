package com.centralis.launcher.core.embed

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.centralis.launcher.MainActivity
import com.centralis.launcher.core.clock.OfflineClockEngine
import com.centralis.launcher.core.telemetry.TelemetryEngine
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.roundToInt

/**
 * Ultra-lightweight (<3MB) View-based overlay dock shown ONLY while an external app
 * (e.g. YouTube, Netflix, OEM Radio, Waze) is active, giving instant 1-tap navigation
 * back into Centralis Cockpit, Music, or Radio.
 */
@AndroidEntryPoint
class CockpitOverlayService : Service() {

    companion object {
        private const val ACTION_SHOW = "com.centralis.launcher.OVERLAY_SHOW"
        private const val ACTION_HIDE = "com.centralis.launcher.OVERLAY_HIDE"
        private const val EXTRA_APP_LABEL = "extra_app_label"
        private const val CHANNEL_ID = "centralis_overlay_channel"
        private const val NOTIF_ID = 2002

        fun show(context: Context, appLabel: String) {
            if (!Settings.canDrawOverlays(context)) return
            val intent = Intent(context, CockpitOverlayService::class.java).apply {
                action = ACTION_SHOW
                putExtra(EXTRA_APP_LABEL, appLabel)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun hide(context: Context) {
            val intent = Intent(context, CockpitOverlayService::class.java).apply {
                action = ACTION_HIDE
            }
            runCatching { context.startService(intent) }
        }
    }

    @Inject lateinit var clockEngine: OfflineClockEngine
    @Inject lateinit var telemetryEngine: TelemetryEngine

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var windowManager: WindowManager? = null
    private var railView: View? = null
    private var topPillView: View? = null
    private var speedTextView: TextView? = null
    private var clockTextView: TextView? = null
    private var appLabelView: TextView? = null
    private var telemetryJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as? WindowManager
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_HIDE -> {
                removeOverlays()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            ACTION_SHOW -> {
                val appLabel = intent.getStringExtra(EXTRA_APP_LABEL) ?: "App Embutido"
                startForeground(NOTIF_ID, buildNotification(appLabel))
                showOverlays(appLabel)
            }
        }
        return START_NOT_STICKY
    }

    private fun showOverlays(appLabel: String) {
        if (!Settings.canDrawOverlays(this)) return
        val wm = windowManager ?: return

        if (railView == null) {
            val rail = buildLeftRail()
            val railParams = WindowManager.LayoutParams(
                dp(68),
                WindowManager.LayoutParams.MATCH_PARENT,
                overlayWindowType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
            }
            runCatching {
                wm.addView(rail, railParams)
                railView = rail
            }
        }

        if (topPillView == null) {
            val pill = buildTopTelemetryPill(appLabel)
            val pillParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                dp(40),
                overlayWindowType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                x = dp(12)
                y = dp(6)
            }
            runCatching {
                wm.addView(pill, pillParams)
                topPillView = pill
            }
        } else {
            appLabelView?.text = appLabel
        }

        if (telemetryJob == null) {
            telemetryJob = serviceScope.launch {
                combine(clockEngine.clockState, telemetryEngine.state) { clk, tel ->
                    clk.timeText to tel.speedKmh.roundToInt()
                }.collect { (time, spd) ->
                    clockTextView?.text = time
                    speedTextView?.text = "$spd km/h"
                }
            }
        }
    }

    private fun buildLeftRail(): View {
        val bg = GradientDrawable().apply {
            setColor(Color.parseColor("#EE0B0F17"))
            setStroke(dp(1), Color.parseColor("#232D42"))
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = bg
            setPadding(dp(6), dp(16), dp(6), dp(16))
        }

        val tabs = listOf(
            "HOME" to MainActivity.TAB_HOME,
            "MAPA" to MainActivity.TAB_MAP,
            "MÚSICA" to MainActivity.TAB_MUSIC,
            "RÁDIO" to MainActivity.TAB_RADIO,
            "VÍDEO" to MainActivity.TAB_VIDEO,
            "CARRO" to MainActivity.TAB_VEHICLE,
            "APPS" to MainActivity.TAB_APPS
        )

        tabs.forEach { (label, tabKey) ->
            val btn = TextView(this).apply {
                text = label
                setTextColor(Color.parseColor("#F4F7FB"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(10), dp(4), dp(10))
                val pillBg = GradientDrawable().apply {
                    setColor(Color.parseColor("#182030"))
                    cornerRadius = dp(10).toFloat()
                    setStroke(dp(1), Color.parseColor("#232D42"))
                }
                background = pillBg
                setOnClickListener { openLauncherTab(tabKey) }
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            ).apply {
                setMargins(0, dp(4), 0, dp(4))
            }
            container.addView(btn, lp)
        }
        return container
    }

    private fun buildTopTelemetryPill(appLabel: String): View {
        val bg = GradientDrawable().apply {
            setColor(Color.parseColor("#E60B0F17"))
            cornerRadius = dp(20).toFloat()
            setStroke(dp(1), Color.parseColor("#38BDF8"))
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = bg
            setPadding(dp(14), dp(4), dp(14), dp(4))
        }

        val appTv = TextView(this).apply {
            text = appLabel
            setTextColor(Color.parseColor("#38BDF8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, 0, dp(10), 0)
        }
        appLabelView = appTv

        val spdTv = TextView(this).apply {
            text = "0 km/h"
            setTextColor(Color.parseColor("#F4F7FB"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, 0, dp(10), 0)
        }
        speedTextView = spdTv

        val clkTv = TextView(this).apply {
            text = "--:--"
            setTextColor(Color.parseColor("#1DB954"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, 0, dp(12), 0)
        }
        clockTextView = clkTv

        val backTv = TextView(this).apply {
            text = "VOLTAR"
            setTextColor(Color.parseColor("#07090E"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#38BDF8"))
                cornerRadius = dp(12).toFloat()
            }
            setOnClickListener { openLauncherTab(MainActivity.TAB_HOME) }
        }

        row.addView(appTv)
        row.addView(spdTv)
        row.addView(clkTv)
        row.addView(backTv)
        return row
    }

    private fun openLauncherTab(tab: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            putExtra(MainActivity.EXTRA_TAB, tab)
        }
        startActivity(intent)
    }

    private fun removeOverlays() {
        telemetryJob?.cancel()
        telemetryJob = null
        railView?.let { runCatching { windowManager?.removeView(it) } }
        topPillView?.let { runCatching { windowManager?.removeView(it) } }
        railView = null
        topPillView = null
    }

    private fun overlayWindowType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).roundToInt()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Barra Cockpit Embutida",
                NotificationManager.IMPORTANCE_LOW
            )
            nm?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(appLabel: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("Centralis Cockpit Ativo")
            .setContentText("Controlando: $appLabel")
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        removeOverlays()
        serviceScope.cancel()
        super.onDestroy()
    }
}
