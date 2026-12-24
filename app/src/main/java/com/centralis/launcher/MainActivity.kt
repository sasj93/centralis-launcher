package com.centralis.launcher

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.core.content.ContextCompat
import com.centralis.launcher.core.embed.CockpitOverlayService
import com.centralis.launcher.core.prefs.ThemeMode
import com.centralis.launcher.ui.CockpitViewModel
import com.centralis.launcher.ui.shell.CockpitShell
import com.centralis.launcher.ui.theme.CentralisTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_TAB = "extra_tab"
        const val TAB_HOME = "home"
        const val TAB_MAP = "map"
        const val TAB_MUSIC = "music"
        const val TAB_RADIO = "radio"
        const val TAB_VIDEO = "video"
        const val TAB_VEHICLE = "vehicle"
        const val TAB_APPS = "apps"
        const val TAB_SETTINGS = "settings"
    }

    private val viewModel: CockpitViewModel by viewModels()

    private val permissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.telemetryEngine.startIfPermitted()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        requestRuntimePermissions()
        handleIntentTab(intent)

        setContent {
            // Collect ONLY theme polarity so 1Hz clock ticks NEVER trigger a full-app recomposition!
            val themeModeFlow = remember { viewModel.settings.map { it.themeMode }.distinctUntilChanged() }
            val solarFlow = remember { viewModel.clockEngine.clockState.map { it.isDaylightBySolar }.distinctUntilChanged() }
            val themeMode by themeModeFlow.collectAsState(initial = ThemeMode.AUTO_SOLAR)
            val isDaySolar by solarFlow.collectAsState(initial = true)
            val headlightsFlow = remember { viewModel.headlightMonitor.state.map { it.headlightsOn }.distinctUntilChanged() }
            val headlightsOn by headlightsFlow.collectAsState(initial = null)
            val darkTheme = when (themeMode) {
                ThemeMode.OBSIDIAN_NIGHT -> true
                ThemeMode.TITANIUM_DAY -> false
                // Same behavior as the factory Topway launcher: headlights on -> dark.
                // Without the ILL signal (emulator / other units) it falls back to sunrise/sunset.
                ThemeMode.AUTO_SOLAR -> headlightsOn == true || !isDaySolar
            }

            CentralisTheme(darkTheme = darkTheme) {
                CockpitShell(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntentTab(intent)
    }

    override fun onResume() {
        super.onResume()
        CockpitOverlayService.hide(this)
        viewModel.telemetryEngine.startIfPermitted()
        viewModel.embeddedAppManager.refreshEnvironmentStatus()
        viewModel.adminManager.refresh()
        if (viewModel.settings.value.termuxAutoKeepAlive) {
            viewModel.termuxBridge.ensureSshDaemonAliveBackground()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) {
            viewModel.telemetryEngine.stop()
            viewModel.obd2Manager.stop()
            viewModel.dynamicsEngine.stop()
            viewModel.radioEngine.release()
            viewModel.audioDspEngine.release()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (viewModel.mediaController.handleSteeringWheelKey(event.keyCode)) {
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun handleIntentTab(intent: Intent?) {
        // Test hooks: the activity is exported, so only debug builds accept them.
        if (BuildConfig.DEBUG) {
            // Remote/test hook: am start ... --es obd_wifi 192.168.0.10:35000
            intent?.getStringExtra("obd_wifi")?.let { spec ->
                intent.removeExtra("obd_wifi")
                val host = spec.substringBefore(':').ifBlank { "auto" }
                val port = spec.substringAfter(':', "35000").toIntOrNull() ?: 35000
                viewModel.obd2Manager.connectWifi(host, port)
            }
            intent?.getStringExtra("can_raw")?.let {
                intent.removeExtra("can_raw")
                viewModel.runCanRaw()
            }
            intent?.getStringExtra("can_sniff")?.let {
                intent.removeExtra("can_sniff")
                viewModel.runSteeringHunt()
            }
        }
        val tab = intent?.getStringExtra(EXTRA_TAB) ?: return
        viewModel.selectTabByRoute(tab)
    }

    private fun requestRuntimePermissions() {
        val needed = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.READ_EXTERNAL_STORAGE)
                add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
                add(Manifest.permission.BLUETOOTH_SCAN)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.READ_MEDIA_AUDIO)
                add(Manifest.permission.READ_MEDIA_VIDEO)
                add(Manifest.permission.READ_MEDIA_IMAGES)
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.filter { perm ->
            ContextCompat.checkSelfPermission(this, perm) != PackageManager.PERMISSION_GRANTED
        }

        if (needed.isNotEmpty()) {
            permissionsLauncher.launch(needed.toTypedArray())
        } else {
            viewModel.telemetryEngine.startIfPermitted()
        }
    }
}
