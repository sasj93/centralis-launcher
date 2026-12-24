package com.centralis.launcher.core.system

import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class HeadUnitAdminStatus(
    val isDeviceAdmin: Boolean = false,
    val isDeviceOwner: Boolean = false,
    val isDefaultHomeLauncher: Boolean = false,
    val canWriteSystemSettings: Boolean = false,
    val canDrawOverlays: Boolean = false,
    val hasNotificationAccess: Boolean = false,
    val hasUsageStatsAccess: Boolean = false,
    val isIgnoringBatteryOptimizations: Boolean = false,
    val hasRootBinary: Boolean = false,
    val hasShizukuInstalled: Boolean = false,
    val screenBrightness0To255: Int = 180
) {
    val grantedCount: Int
        get() = listOf(
            isDeviceAdmin,
            isDefaultHomeLauncher,
            canWriteSystemSettings,
            canDrawOverlays,
            hasNotificationAccess,
            hasUsageStatsAccess,
            isIgnoringBatteryOptimizations
        ).count { it }

    val totalChecklistCount: Int = 7
}

@Singleton
class HeadUnitAdminManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val adminComponent = ComponentName(context, CentralisDeviceAdminReceiver::class.java)
    private val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager

    private val _status = MutableStateFlow(HeadUnitAdminStatus())
    val status: StateFlow<HeadUnitAdminStatus> = _status.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        val isAdmin = runCatching { dpm?.isAdminActive(adminComponent) == true }.getOrDefault(false)
        val isOwner = runCatching { dpm?.isDeviceOwnerApp(context.packageName) == true }.getOrDefault(false)
        val isHome = runCatching {
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val resolved = context.packageManager.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            resolved?.activityInfo?.packageName == context.packageName
        }.getOrDefault(false)

        val canWrite = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching { Settings.System.canWrite(context) }.getOrDefault(false)
        } else true

        val canOverlay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)
        } else true

        val notifAccess = runCatching {
            NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
        }.getOrDefault(false)

        val usageAccess = checkUsageStatsPermission()

        val batteryUnrestricted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                pm?.isIgnoringBatteryOptimizations(context.packageName) == true
            }.getOrDefault(false)
        } else true

        val hasRoot = listOf(
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/vendor/bin/su",
            "/su/bin/su"
        ).any { File(it).exists() }

        val hasShizuku = runCatching {
            context.packageManager.getPackageInfo("moe.shizuku.privileged.api", 0)
            true
        }.getOrDefault(false)

        val brightness = runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 180)
        }.getOrDefault(180).coerceIn(10, 255)

        _status.value = HeadUnitAdminStatus(
            isDeviceAdmin = isAdmin,
            isDeviceOwner = isOwner,
            isDefaultHomeLauncher = isHome,
            canWriteSystemSettings = canWrite,
            canDrawOverlays = canOverlay,
            hasNotificationAccess = notifAccess,
            hasUsageStatsAccess = usageAccess,
            isIgnoringBatteryOptimizations = batteryUnrestricted,
            hasRootBinary = hasRoot,
            hasShizukuInstalled = hasShizuku,
            screenBrightness0To255 = brightness
        )
    }

    fun requestDeviceAdmin() {
        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent)
            putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "Concede à Centralis privilégios de Administrador do Dispositivo para gerenciar tela, bloqueio e controles automotivos da central."
            )
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun openHomeLauncherSettings() {
        val intent = Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun requestWriteSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val intent = Intent(
                Settings.ACTION_MANAGE_WRITE_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
        }
    }

    fun requestOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
        }
    }

    fun openNotificationListenerSettings() {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun openUsageAccessSettings() {
        val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun requestIgnoreBatteryOptimizations() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val intent = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val ok = runCatching { context.startActivity(intent); true }.getOrDefault(false)
            if (!ok) {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
        }
    }

    fun setSystemBrightness(value0To255: Int) {
        val clamped = value0To255.coerceIn(10, 255)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.System.canWrite(context)) {
            requestWriteSettings()
            return
        }
        runCatching {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS,
                clamped
            )
            _status.value = _status.value.copy(screenBrightness0To255 = clamped)
        }
    }

    fun lockScreenIfAdmin(): Boolean {
        return runCatching {
            if (dpm?.isAdminActive(adminComponent) == true) {
                dpm.lockNow()
                true
            } else {
                requestDeviceAdmin()
                false
            }
        }.getOrDefault(false)
    }

    fun enableFreeformIfRoot(): Boolean {
        return runCatching {
            val proc = ProcessBuilder("su", "-c", "settings put global enable_freeform_support 1")
                .redirectErrorStream(true)
                .start()
            proc.waitFor() == 0
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    private fun checkUsageStatsPermission(): Boolean {
        return runCatching {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    android.os.Process.myUid(),
                    context.packageName
                )
            } else {
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    android.os.Process.myUid(),
                    context.packageName
                )
            }
            mode == AppOpsManager.MODE_ALLOWED
        }.getOrDefault(false)
    }
}
