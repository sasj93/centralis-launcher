package com.centralis.launcher.ui.shell

import android.graphics.Rect
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.GpsOff
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.foundation.border
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.centralis.launcher.core.clock.ClockSyncSource
import com.centralis.launcher.core.prefs.DriverSide
import com.centralis.launcher.core.prefs.SpeedUnit
import com.centralis.launcher.core.prefs.ThemeMode
import com.centralis.launcher.core.telemetry.SpeedAlertLevel
import com.centralis.launcher.ui.CockpitTab
import com.centralis.launcher.ui.CockpitViewModel
import com.centralis.launcher.ui.apps.AppDrawerScreen
import com.centralis.launcher.ui.embed.CarRadioScreen
import com.centralis.launcher.ui.embed.EmbeddedStageScreen
import com.centralis.launcher.ui.home.CockpitHomeScreen
import com.centralis.launcher.ui.settings.SettingsScreen
import com.centralis.launcher.ui.theme.BrazilianSpeedLimitSign
import com.centralis.launcher.ui.theme.LocalCentralisPalette
import com.centralis.launcher.ui.theme.automotiveCarbonModifier
import com.centralis.launcher.ui.vehicle.VehicleTelemetryScreen
import kotlin.math.roundToInt

@Composable
fun CockpitShell(viewModel: CockpitViewModel) {
    val palette = LocalCentralisPalette.current
    val settings by viewModel.settings.collectAsState()
    val activeTab by viewModel.activeTab.collectAsState()
    val dimmerActive by viewModel.dimmerActive.collectAsState()
    // The app root observes only what it draws itself (the alert to show, call on/off): the full
    // radar / Bluetooth / vehicle-signal states change every second and stay inside their screens.

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.ground)
            .windowInsetsPadding(WindowInsets.systemBars)
    ) {
        val railContent: @Composable () -> Unit = {
            CockpitNavigationRail(
                activeTab = activeTab,
                viewModel = viewModel
            )
        }

        val stageColumn: @Composable (Modifier) -> Unit = { mod ->
            Column(modifier = mod.fillMaxHeight()) {
                TopTelemetryBar(
                    activeTab = activeTab,
                    viewModel = viewModel
                )

                // Full-bleed Seamless Automotive Stage (no outer box-in-a-box frame!)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clipToBounds()
                        .onGloballyPositioned { coords ->
                            val b = coords.boundsInWindow()
                            viewModel.onStageBoundsMeasured(
                                Rect(
                                    b.left.roundToInt(),
                                    b.top.roundToInt(),
                                    b.right.roundToInt(),
                                    b.bottom.roundToInt()
                                )
                            )
                        }
                ) {
                    when (activeTab) {
                        CockpitTab.HOME -> CockpitHomeScreen(viewModel)
                        CockpitTab.MUSIC -> EmbeddedStageScreen(viewModel, slotTab = CockpitTab.MUSIC)
                        CockpitTab.RADIO -> CarRadioScreen(viewModel)
                        CockpitTab.PHONE -> com.centralis.launcher.ui.phone.PhoneScreen(viewModel)
                        CockpitTab.VIDEO -> EmbeddedStageScreen(viewModel, slotTab = CockpitTab.VIDEO)
                        CockpitTab.VEHICLE -> VehicleTelemetryScreen(viewModel)
                        CockpitTab.APPS -> AppDrawerScreen(viewModel)
                        CockpitTab.SETTINGS -> SettingsScreen(viewModel)
                    }

                    // Centralis' own file manager, over whatever tab is open.
                    val filesOpen by viewModel.filesOpen.collectAsState()
                    if (filesOpen) com.centralis.launcher.ui.files.FileManagerScreen(viewModel) { viewModel.closeFiles() }

                }
            }
        }

        Row(modifier = Modifier.fillMaxSize()) {
            if (settings.driverSide == DriverSide.LEFT) {
                railContent()
                stageColumn(Modifier.weight(1f))
            } else {
                stageColumn(Modifier.weight(1f))
                railContent()
            }
        }

        // Fill-up noticed by the fuel level sensor: quick form, only while stopped.
        val refuelPrompt by viewModel.obd2Manager.refuelDetector.prompt.collectAsState()
        // Only "stopped or not" matters here: observing the whole telemetry at the app root made
        // every speed sample recompose the entire cockpit.
        val stoppedFlow = remember { viewModel.telemetryEngine.liveSpeedKmh.map { it < 5f }.distinctUntilChanged() }
        val isStopped by stoppedFlow.collectAsState(initial = true)
        refuelPrompt?.takeIf { isStopped }?.let { prompt ->
            val ledger by viewModel.obd2Manager.fuelLedger.state.collectAsState()
            com.centralis.launcher.ui.vehicle.RefuelSheet(
                prompt = prompt,
                ledger = ledger,
                defaultFuel = ledger.history.firstOrNull()?.fuel ?: com.centralis.launcher.core.obd.PumpFuel.GASOLINA,
                tankLiters = settings.tankCapacityLiters,
                fallbackPrice = settings.fuelPricePerLiter.toDouble(),
                onDismiss = { viewModel.obd2Manager.refuelDetector.dismissPrompt() },
                onSave = { l, f, full, price -> viewModel.registerRefuel(l, f, full, price, prompt) }
            )
        }



        val hasCallFlow = remember { viewModel.btBridge.state.map { it.hasCall }.distinctUntilChanged() }
        val hasCall by hasCallFlow.collectAsState(initial = false)
        AnimatedVisibility(
            visible = hasCall,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            // Full phone state is collected only while the call card is on screen.
            val btPhone by viewModel.btBridge.state.collectAsState()
            com.centralis.launcher.ui.phone.BtCallOverlay(btPhone, viewModel.btBridge)
        }

        AnimatedVisibility(
            visible = dimmerActive,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            HighwayDimmerOverlay(
                viewModel = viewModel,
                onDismiss = { viewModel.toggleDimmer(false) }
            )
        }
    }
}

@Composable
private fun CockpitNavigationRail(
    activeTab: CockpitTab,
    viewModel: CockpitViewModel
) {
    val palette = LocalCentralisPalette.current
    // Only the two booleans behind the live dots: track/position updates never reach the rail.
    val playingFlow = remember { viewModel.mediaController.mediaState.map { it.isPlaying }.distinctUntilChanged() }
    val isPlaying by playingFlow.collectAsState(initial = false)
    val btFlow = remember { viewModel.btBridge.state.map { it.connected }.distinctUntilChanged() }
    val btConnected by btFlow.collectAsState(initial = false)

    val tabs = remember {
        listOf(
            Triple(CockpitTab.HOME, "Cockpit", Icons.Rounded.Dashboard),
            Triple(CockpitTab.MUSIC, "Música", Icons.Rounded.MusicNote),
            Triple(CockpitTab.RADIO, "Rádio", Icons.Rounded.Radio),
            Triple(CockpitTab.PHONE, "Telefone", Icons.Rounded.Phone),
            Triple(CockpitTab.VIDEO, "Vídeos", Icons.Rounded.OndemandVideo),
            Triple(CockpitTab.VEHICLE, "Veículo", Icons.Rounded.DirectionsCar),
            Triple(CockpitTab.APPS, "Apps", Icons.Rounded.Apps),
            Triple(CockpitTab.SETTINGS, "Ajustes", Icons.Rounded.Settings)
        )
    }

    // Nine equal cells that share the full height: every destination is a ~92 x 75 dp target on the
    // 720 dp screen, with no dead gaps between them.
    Column(
        modifier = Modifier
            .width(92.dp)
            .fillMaxHeight()
            .background(palette.surfaceRail)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        tabs.forEach { (tab, label, icon) ->
            RailDestinationButton(
                label = label,
                icon = icon,
                selected = activeTab == tab,
                accent = when (tab) {
                    CockpitTab.MUSIC -> palette.accentEmerald
                    CockpitTab.RADIO -> palette.accentAmber
                    else -> palette.accentCyan
                },
                showLiveDot = (tab == CockpitTab.MUSIC && isPlaying) || (tab == CockpitTab.PHONE && btConnected),
                onClick = { viewModel.selectTab(tab) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun RailDestinationButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    accent: Color,
    showLiveDot: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalCentralisPalette.current

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(80.dp)
                .height(62.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(if (selected) accent.copy(alpha = if (palette.isDark) 0.16f else 0.14f) else Color.Transparent),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (selected) accent else palette.textSecondary,
                    modifier = Modifier.size(28.dp)
                )
                if (showLiveDot) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .align(Alignment.TopEnd)
                            .clip(CircleShape)
                            .background(palette.accentEmerald)
                    )
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) palette.textPrimary else palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** The few slow-changing facts the top bar shows; fast telemetry never recomposes the bar. */
private data class TopBarGps(val hasFix: Boolean, val sats: Int, val heading: String, val level: SpeedAlertLevel)
private data class TopBarObd(val alerts: Int, val critical: Boolean, val coolantC: Int)

@Composable
private fun TopTelemetryBar(
    activeTab: CockpitTab,
    viewModel: CockpitViewModel
) {
    val palette = LocalCentralisPalette.current
    val settings by viewModel.settings.collectAsState()
    val isHome = activeTab == CockpitTab.HOME

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .padding(horizontal = 14.dp)
    ) {
        Row(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth(0.385f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (isHome) {
                // The cockpit panel already shows speed, street and media: greet instead of repeating.
                val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
                Text(
                    text = when (hour) { in 5..11 -> "Bom dia"; in 12..17 -> "Boa tarde"; else -> "Boa noite" },
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.textPrimary,
                    modifier = Modifier.padding(start = 4.dp)
                )
            } else {
                TopBarSpeedAndRoad(viewModel, settings.speedUnit, settings.speedLimitKmh, Modifier.weight(1f, fill = false))
                TopBarNowPlaying(viewModel)
            }
            TopBarObdChips(viewModel)
        }

        TopBarClock(viewModel, Modifier.align(Alignment.Center))

        Row(
            modifier = Modifier.align(Alignment.CenterEnd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TopBarVolume(viewModel)
            TopBarGpsChip(viewModel)

            // Cycles Auto (headlights + sun) -> Always dark -> Always light -> Auto.
            val themeMode = settings.themeMode
            TopBarIconButton(
                icon = when (themeMode) {
                    ThemeMode.AUTO_SOLAR -> Icons.Rounded.BrightnessAuto
                    ThemeMode.OBSIDIAN_NIGHT -> Icons.Rounded.DarkMode
                    ThemeMode.TITANIUM_DAY -> Icons.Rounded.WbSunny
                },
                description = when (themeMode) {
                    ThemeMode.AUTO_SOLAR -> "Tema automático (farol + sol)"
                    ThemeMode.OBSIDIAN_NIGHT -> "Tema sempre escuro"
                    ThemeMode.TITANIUM_DAY -> "Tema sempre claro"
                },
                tint = if (themeMode == ThemeMode.AUTO_SOLAR) palette.accentEmerald else palette.accentAmber
            ) {
                viewModel.setThemeMode(
                    when (themeMode) {
                        ThemeMode.AUTO_SOLAR -> ThemeMode.OBSIDIAN_NIGHT
                        ThemeMode.OBSIDIAN_NIGHT -> ThemeMode.TITANIUM_DAY
                        ThemeMode.TITANIUM_DAY -> ThemeMode.AUTO_SOLAR
                    }
                )
            }

            TopBarIconButton(Icons.Rounded.Bedtime, "Modo Estrada Noturno (OLED)", palette.textSecondary) {
                viewModel.toggleDimmer(true)
            }
        }
    }
}

@Composable
private fun TopBarIconButton(icon: ImageVector, description: String, tint: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .then(automotiveCarbonModifier(CircleShape))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun TopBarSpeedAndRoad(viewModel: CockpitViewModel, unit: SpeedUnit, fallbackLimit: Int, modifier: Modifier = Modifier) {
    val palette = LocalCentralisPalette.current
    val mph = unit == SpeedUnit.MPH
    val liveSpeed by com.centralis.launcher.ui.common.rememberLiveInt(viewModel.telemetryEngine.liveSpeedKmh)
    val demoSpeed = -1
    val gps by rememberTopBarGps(viewModel)

    val speedKmh = if (demoSpeed >= 0) demoSpeed else liveSpeed
    val limit = fallbackLimit
    val over = speedKmh > limit + 3
    val speedColor = when {
        over || gps.level == SpeedAlertLevel.OVERSPEED -> palette.accentCrimson
        gps.level == SpeedAlertLevel.WARNING -> palette.accentAmber
        else -> palette.textPrimary
    }

    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "${if (mph) (speedKmh * 0.621371f).roundToInt() else speedKmh}",
                style = MaterialTheme.typography.displaySmall,
                fontSize = 32.sp,
                lineHeight = 34.sp,
                fontWeight = FontWeight.Bold,
                color = speedColor
            )
            Text(
                text = if (mph) "mph" else "km/h",
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary,
                modifier = Modifier.padding(bottom = 6.dp)
            )
        }
        BrazilianSpeedLimitSign(limitKmh = limit, sizeDp = 36.dp, isOverspeeding = over)
        Text(
            text = gps.heading,
            style = MaterialTheme.typography.titleSmall,
            color = palette.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
    }
}

@Composable
private fun rememberTopBarGps(viewModel: CockpitViewModel): androidx.compose.runtime.State<TopBarGps> {
    val flow = remember {
        viewModel.telemetryEngine.state.map {
            // Heading rounded to 10 degrees: enough for a glance, and it stops per-sample updates.
            TopBarGps(it.hasGpsFix, it.satellitesUsed, "${it.cardinalDirection} ${(it.bearingDeg / 10f).roundToInt() * 10}°", it.speedAlertLevel)
        }.distinctUntilChanged()
    }
    return flow.collectAsState(initial = TopBarGps(false, 0, "", SpeedAlertLevel.NORMAL))
}

@Composable
private fun TopBarNowPlaying(viewModel: CockpitViewModel) {
    val palette = LocalCentralisPalette.current
    val flow = remember { viewModel.nowPlaying.map { it.isPlaying to it.title }.distinctUntilChanged() }
    val np by flow.collectAsState(initial = false to "")
    Row(
        modifier = Modifier
            .height(48.dp)
            .then(automotiveCarbonModifier(RoundedCornerShape(24.dp)))
            .clickable { viewModel.nowPlayingOpen() },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable { viewModel.nowPlayingTogglePlay() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (np.first) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (np.first) "Pausar" else "Tocar",
                tint = palette.accentEmerald,
                modifier = Modifier.size(28.dp)
            )
        }
        Text(
            text = np.second,
            style = MaterialTheme.typography.titleSmall,
            color = palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(132.dp).padding(end = 14.dp)
        )
    }
}

@Composable
private fun TopBarObdChips(viewModel: CockpitViewModel) {
    val palette = LocalCentralisPalette.current
    val flow = remember {
        viewModel.obd2Manager.uiState.map {
            TopBarObd(it.healthReport.alerts.size, it.healthReport.criticalCount > 0, it.coolantTempC)
        }.distinctUntilChanged()
    }
    val obd by flow.collectAsState(initial = TopBarObd(0, false, 0))

    if (obd.alerts > 0) {
        val alertColor = if (obd.critical) palette.accentCrimson else palette.accentAmber
        Row(
            modifier = Modifier
                .height(48.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(alertColor.copy(alpha = 0.16f))
                .clickable { viewModel.selectTab(CockpitTab.VEHICLE) }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(Icons.Rounded.WarningAmber, contentDescription = "Alertas do veículo", tint = alertColor, modifier = Modifier.size(22.dp))
            Text(
                text = if (obd.critical) "Crítico (${obd.alerts})" else "${obd.alerts}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = alertColor,
                maxLines = 1
            )
        }
    }

    if (obd.coolantC > 0) {
        val coolantColor = when {
            obd.coolantC >= 112 -> palette.accentCrimson
            obd.coolantC >= 104 -> palette.accentAmber
            obd.coolantC < 60 -> palette.accentCyan
            else -> palette.accentEmerald
        }
        Row(
            modifier = Modifier
                .height(48.dp)
                .then(automotiveCarbonModifier(RoundedCornerShape(24.dp)))
                .clickable { viewModel.selectTab(CockpitTab.VEHICLE) }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(Icons.Rounded.Thermostat, contentDescription = "Temperatura do motor", tint = coolantColor, modifier = Modifier.size(20.dp))
            Text(
                text = "${obd.coolantC}°",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun TopBarClock(viewModel: CockpitViewModel, modifier: Modifier = Modifier) {
    val palette = LocalCentralisPalette.current
    val clock by viewModel.clockEngine.clockState.collectAsState()
    val syncDotColor = when (clock.syncSource) {
        ClockSyncSource.GNSS_NMEA, ClockSyncSource.GPS_FIX -> palette.accentEmerald
        ClockSyncSource.OFFLINE_ANCHOR, ClockSyncSource.MANUAL -> palette.accentAmber
        ClockSyncSource.RTC_LOCAL -> palette.accentCyan
    }
    // Pure typography, no capsule: the clock is the calm centre of the bar.
    Row(
        modifier = modifier
            .height(56.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable { viewModel.selectTab(CockpitTab.SETTINGS) }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = if (clock.amPmText.isBlank()) clock.timeText else "${clock.timeText} ${clock.amPmText}",
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
            color = palette.textPrimary
        )
        Column {
            Text(clock.dateText, style = MaterialTheme.typography.titleSmall, color = palette.textSecondary)
            // Clock source (GPS / offline anchor / RTC) as a small coloured dash under the date.
            Box(modifier = Modifier.padding(top = 3.dp).size(width = 18.dp, height = 3.dp).clip(CircleShape).background(syncDotColor))
        }
    }
}

@Composable
private fun TopBarGpsChip(viewModel: CockpitViewModel) {
    val palette = LocalCentralisPalette.current
    val gps by rememberTopBarGps(viewModel)
    Row(
        modifier = Modifier
            .height(48.dp)
            .then(automotiveCarbonModifier(RoundedCornerShape(24.dp)))
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = if (gps.hasFix) Icons.Rounded.GpsFixed else Icons.Rounded.GpsOff,
            contentDescription = if (gps.hasFix) "GPS com sinal" else "GPS sem sinal",
            tint = if (gps.hasFix) palette.accentEmerald else palette.accentAmber,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = if (gps.sats > 0) "${gps.sats}" else "GPS",
            style = MaterialTheme.typography.titleSmall,
            color = palette.textSecondary
        )
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun TopBarVolume(viewModel: CockpitViewModel) {
    val palette = LocalCentralisPalette.current
    val audioState by viewModel.audioDspEngine.state.collectAsState()
    var showVolumeMenu by remember { mutableStateOf(false) }
    Box {
        // The car's real volume is the MCU master (0..30); STREAM_MUSIC only when it isn't reachable.
        val hwVol = audioState.hwVolume
        VolumeDragPill(
            level = hwVol ?: audioState.streamVolume,
            max = if (hwVol != null) audioState.hwVolumeMax else audioState.maxStreamVolume,
            onSet = { v -> if (hwVol != null) viewModel.audioDspEngine.setHardwareVolume(v) else viewModel.audioDspEngine.setStreamVolume(v) },
            onTap = {
                viewModel.audioDspEngine.refreshVolume()
                showVolumeMenu = true
            }
        )
        DropdownMenu(
            expanded = showVolumeMenu,
            onDismissRequest = { showVolumeMenu = false },
            modifier = Modifier
                .background(palette.surfaceElevated)
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .width(280.dp)
        ) {
            Text(
                text = if (hwVol != null) "Volume  ${audioState.hwVolume}/${audioState.hwVolumeMax}" else "Volume de mídia  ${audioState.streamVolume}/${audioState.maxStreamVolume}",
                style = MaterialTheme.typography.titleSmall,
                color = palette.textPrimary
            )
            Slider(
                value = (hwVol ?: audioState.streamVolume).toFloat(),
                onValueChange = { if (hwVol != null) viewModel.audioDspEngine.setHardwareVolume(it.roundToInt()) else viewModel.audioDspEngine.setStreamVolume(it.roundToInt()) },
                valueRange = 0f..(if (hwVol != null) audioState.hwVolumeMax else audioState.maxStreamVolume).coerceAtLeast(1).toFloat(),
                colors = SliderDefaults.colors(thumbColor = palette.accentCyan, activeTrackColor = palette.accentCyan, inactiveTrackColor = palette.rimHairline),
                track = { st ->
                    SliderDefaults.Track(
                        sliderState = st,
                        modifier = Modifier.height(8.dp),
                        colors = SliderDefaults.colors(activeTrackColor = palette.accentCyan, inactiveTrackColor = palette.rimHairline),
                        drawStopIndicator = null,
                        thumbTrackGapSize = 0.dp
                    )
                },
                modifier = Modifier.height(48.dp)
            )
        }
    }
}

@Composable
private fun HighwayDimmerOverlay(
    viewModel: CockpitViewModel,
    onDismiss: () -> Unit
) {
    val clock by viewModel.clockEngine.clockState.collectAsState()
    val telemetry by viewModel.telemetryEngine.state.collectAsState()
    val media by viewModel.mediaController.mediaState.collectAsState()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Text(
                text = clock.timeText,
                fontSize = 96.sp,
                fontWeight = FontWeight.Light,
                color = Color(0xFFD97706).copy(alpha = 0.85f)
            )
            Text(
                text = "${telemetry.speedKmh.roundToInt()} km/h  •  ${telemetry.cardinalDirection}",
                fontSize = 28.sp,
                fontWeight = FontWeight.Medium,
                color = Color(0xFF9CA3AF).copy(alpha = 0.72f)
            )
            if (media.isPlaying) {
                Text(
                    text = "♪ ${media.title} — ${media.artist}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color(0xFF1DB954).copy(alpha = 0.75f)
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Toque em qualquer lugar para retornar ao Cockpit",
                style = MaterialTheme.typography.titleSmall,
                color = Color(0xFF6B6B75)
            )
        }
    }
}



/**
 * Volume pill for driving: press and slide left/right to lower/raise (one step every ~14 dp, with a
 * haptic tick), tap to open the precise slider. The fill shows the level at a glance.
 */
@Composable
private fun VolumeDragPill(level: Int, max: Int, onSet: (Int) -> Unit, onTap: () -> Unit) {
    val palette = LocalCentralisPalette.current
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val stepPx = with(density) { 14.dp.toPx() }
    val safeMax = max.coerceAtLeast(1)
    var shown by remember { mutableStateOf(level) }
    var dragging by remember { mutableStateOf(false) }
    if (!dragging && shown != level) shown = level
    val latestLevel by androidx.compose.runtime.rememberUpdatedState(level)
    val latestSet by androidx.compose.runtime.rememberUpdatedState(onSet)
    val fraction = shown.coerceIn(0, safeMax) / safeMax.toFloat()
    val accent = if (dragging) palette.accentCyan else palette.accentCyan.copy(alpha = 0.75f)
    Box(
        modifier = Modifier
            .height(48.dp)
            .width(150.dp)
            .then(automotiveCarbonModifier(RoundedCornerShape(24.dp), if (dragging) palette.accentCyan else null))
            .pointerInput(Unit) {
                var start = 0
                var acc = 0f
                detectHorizontalDragGestures(
                    onDragStart = { start = latestLevel; acc = 0f; dragging = true; shown = latestLevel },
                    onDragEnd = { dragging = false },
                    onDragCancel = { dragging = false }
                ) { change, dx ->
                    change.consume()
                    acc += dx
                    val target = (start + (acc / stepPx).toInt()).coerceIn(0, safeMax)
                    if (target != shown) {
                        shown = target
                        latestSet(target)
                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                    }
                }
            }
            .clickable(onClick = onTap)
    ) {
        // level fill (drawn, no layout work while dragging)
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(fraction)
                .background(accent.copy(alpha = if (dragging) 0.34f else 0.20f))
        )
        Row(
            modifier = Modifier.fillMaxSize().padding(start = 14.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Icon(
                imageVector = if (shown == 0) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                contentDescription = "Volume (arraste para ajustar)",
                tint = palette.textPrimary,
                modifier = Modifier.size(24.dp)
            )
            Text("$shown", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = palette.textPrimary)
        }
    }
}
