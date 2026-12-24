package com.centralis.launcher.core.embed

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.provider.Settings
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.centralis.launcher.core.prefs.CentralisPreferences
import com.centralis.launcher.core.prefs.InternalSlotIds
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

enum class AppSlotCategory(val label: String) {
    NAVIGATION("Navegação Offline"),
    MUSIC("Música"),
    RADIO("Rádio"),
    VIDEO("Streaming & Vídeo")
}

enum class AppCategoryFilter(val label: String) {
    ALL("Todos"),
    MEDIA("Mídia"),
    NAVIGATION("Navegação"),
    SYSTEM("Sistema")
}

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val category: AppCategoryFilter,
    val isRadioCandidate: Boolean = false,
    val isVideoCandidate: Boolean = false,
    val isNavCandidate: Boolean = false
)

data class EmbedEnvironmentStatus(
    val freeformEnabledInSystem: Boolean = false,
    val overlayPermissionGranted: Boolean = false,
    val mediaListenerGranted: Boolean = false
)

@Singleton
class EmbeddedAppManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferences: CentralisPreferences
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val iconCache = ConcurrentHashMap<String, ImageBitmap>()

    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppInfo>> = _installedApps.asStateFlow()

    private val _stageBoundsPx = MutableStateFlow<Rect?>(null)
    val stageBoundsPx: StateFlow<Rect?> = _stageBoundsPx.asStateFlow()

    private val _envStatus = MutableStateFlow(readEnvironmentStatus())
    val envStatus: StateFlow<EmbedEnvironmentStatus> = _envStatus.asStateFlow()

    private val _lastEmbeddedPackage = MutableStateFlow<String?>(null)
    val lastEmbeddedPackage: StateFlow<String?> = _lastEmbeddedPackage.asStateFlow()

    private val _lastLaunchMessage = MutableStateFlow<String?>(null)
    val lastLaunchMessage: StateFlow<String?> = _lastLaunchMessage.asStateFlow()

    init {
        refreshInstalledApps()
    }

    fun updateStageBounds(rect: Rect) {
        if (rect.width() > 100 && rect.height() > 100) {
            _stageBoundsPx.value = rect
        }
    }

    fun refreshEnvironmentStatus(): EmbedEnvironmentStatus {
        val next = readEnvironmentStatus()
        _envStatus.value = next
        return next
    }

    private fun readEnvironmentStatus(): EmbedEnvironmentStatus {
        val freeform = runCatching {
            Settings.Global.getInt(context.contentResolver, "enable_freeform_support", 0) == 1
        }.getOrDefault(false)
        val overlay = Settings.canDrawOverlays(context)
        val enabledListeners = runCatching {
            Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: ""
        }.getOrDefault("")
        val mediaGranted = enabledListeners.contains(context.packageName)

        return EmbedEnvironmentStatus(
            freeformEnabledInSystem = freeform,
            overlayPermissionGranted = overlay,
            mediaListenerGranted = mediaGranted
        )
    }

    fun refreshInstalledApps() {
        scope.launch {
            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, 0)
            }

            val list = resolved
                .map { it.activityInfo.applicationInfo }
                .distinctBy { it.packageName }
                .filter { it.packageName != context.packageName }
                .map { appInfo ->
                    val pkg = appInfo.packageName
                    val label = pm.getApplicationLabel(appInfo)?.toString() ?: pkg
                    val lowPkg = pkg.lowercase()
                    val lowLbl = label.lowercase()

                    val isNav = lowPkg.contains("maps") || lowPkg.contains("waze") ||
                        lowPkg.contains("osmand") || lowPkg.contains("organic") ||
                        lowPkg.contains("igo") || lowPkg.contains("sygic") ||
                        lowPkg.contains("magicearth") || lowPkg.contains("tomtom")
                    val isRadio = lowPkg.contains("radio") || lowLbl.contains("rádio") ||
                        lowLbl.contains("radio") || lowPkg.contains("fm") || lowPkg.contains("tunein")
                    val isVideo = lowPkg.contains("youtube") || lowPkg.contains("netflix") ||
                        lowPkg.contains("amazon.avod") || lowPkg.contains("primevideo") ||
                        lowPkg.contains("disney") || lowPkg.contains("globo") ||
                        lowPkg.contains("hbo") || lowPkg.contains("max") ||
                        lowPkg.contains("vlc") || lowPkg.contains("smarttube") ||
                        lowPkg.contains("iptv") || lowPkg.contains("plex")
                    val isMusic = lowPkg.contains("spotify") || lowPkg.contains("music") ||
                        lowPkg.contains("deezer") || lowPkg.contains("tidal") ||
                        lowPkg.contains("musicolet") || lowPkg.contains("poweramp") ||
                        lowPkg.contains("aimp")

                    val cat = when {
                        isNav -> AppCategoryFilter.NAVIGATION
                        isRadio || isVideo || isMusic -> AppCategoryFilter.MEDIA
                        (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 -> AppCategoryFilter.SYSTEM
                        else -> AppCategoryFilter.ALL
                    }

                    InstalledAppInfo(
                        packageName = pkg,
                        label = label,
                        category = cat,
                        isRadioCandidate = isRadio,
                        isVideoCandidate = isVideo,
                        isNavCandidate = isNav
                    )
                }
                .sortedBy { it.label.lowercase() }

            _installedApps.value = list
        }
    }

    fun getAppLabel(packageName: String): String {
        return when (packageName) {
            InternalSlotIds.OFFLINE_NAV -> "Centralis Mapas Offline"
            InternalSlotIds.RADIO -> "Rádio Sintonizador"
            InternalSlotIds.NONE -> "Não configurado"
            else -> _installedApps.value.firstOrNull { it.packageName == packageName }?.label ?: packageName
        }
    }

    fun loadAppIcon(packageName: String): ImageBitmap? {
        iconCache[packageName]?.let { return it }
        val drawable = runCatching { context.packageManager.getApplicationIcon(packageName) }.getOrNull()
            ?: return null
        val bmp = drawableToSmallRgb565Bitmap(drawable, sizePx = 96) ?: return null
        val img = bmp.asImageBitmap()
        if (iconCache.size > 48) {
            iconCache.clear()
        }
        iconCache[packageName] = img
        return img
    }

    fun clearIconCache() {
        iconCache.clear()
    }

    fun launchEmbedded(
        packageName: String,
        useStageBounds: Boolean,
        enableOverlayDock: Boolean
    ): Boolean {
        if (packageName.isBlank() || packageName.startsWith("internal://")) return false
        val pm = context.packageManager
        val launchIntent = pm.getLaunchIntentForPackage(packageName)
        if (launchIntent == null) {
            _lastLaunchMessage.value = "Aplicativo $packageName não encontrado"
            return false
        }

        val env = refreshEnvironmentStatus()
        val bounds = _stageBoundsPx.value

        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (useStageBounds && env.freeformEnabledInSystem && bounds != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
        }

        val options = ActivityOptions.makeBasic()
        if (useStageBounds && bounds != null && env.freeformEnabledInSystem) {
            options.launchBounds = bounds
            // Reflective WINDOWING_MODE_FREEFORM = 5 for Android 9-15 without hidden API build error
            runCatching {
                val method = ActivityOptions::class.java.getMethod(
                    "setLaunchWindowingMode",
                    Int::class.javaPrimitiveType
                )
                method.invoke(options, 5)
            }
        }

        val started = runCatching {
            context.startActivity(launchIntent, options.toBundle())
            true
        }.getOrElse {
            runCatching {
                context.startActivity(launchIntent)
                true
            }.getOrDefault(false)
        }

        if (started) {
            _lastEmbeddedPackage.value = packageName
            _lastLaunchMessage.value = if (useStageBounds && env.freeformEnabledInSystem) {
                "Embutido no palco (${getAppLabel(packageName)})"
            } else {
                "Aberto com Barra Cockpit (${getAppLabel(packageName)})"
            }

            if (enableOverlayDock && env.overlayPermissionGranted) {
                CockpitOverlayService.show(context, getAppLabel(packageName))
            }
        }
        return started
    }

    fun assignSlot(slot: AppSlotCategory, packageName: String) {
        scope.launch {
            when (slot) {
                AppSlotCategory.RADIO -> preferences.setRadioPackage(packageName)
                AppSlotCategory.MUSIC -> preferences.setMusicPackage(packageName)
                AppSlotCategory.NAVIGATION -> preferences.setNavPackage(packageName)
                AppSlotCategory.VIDEO -> {
                    preferences.setVideoPrimaryPackage(packageName)
                    if (!packageName.startsWith("internal://") && packageName.isNotBlank()) {
                        preferences.toggleVideoPinnedPackage(packageName)
                    }
                }
            }
        }
    }

    private fun drawableToSmallRgb565Bitmap(drawable: Drawable, sizePx: Int): Bitmap? {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return Bitmap.createScaledBitmap(drawable.bitmap, sizePx, sizePx, true)
        }
        return runCatching {
            val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, sizePx, sizePx)
            drawable.draw(canvas)
            bitmap
        }.getOrNull()
    }
}
