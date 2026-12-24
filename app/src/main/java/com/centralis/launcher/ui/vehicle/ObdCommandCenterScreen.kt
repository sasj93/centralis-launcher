package com.centralis.launcher.ui.vehicle

import com.centralis.launcher.ui.theme.onAccent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import com.centralis.launcher.core.obd.FuelLedgerState
import com.centralis.launcher.core.obd.PumpFuel
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.centralis.launcher.core.obd.DtcCategory
import com.centralis.launcher.core.obd.DtcCode
import com.centralis.launcher.core.obd.HealthSeverity
import com.centralis.launcher.core.obd.HealthStatus
import com.centralis.launcher.core.obd.ObdConnectionStatus
import com.centralis.launcher.core.obd.ObdDeviceInfo
import com.centralis.launcher.core.obd.ObdState
import com.centralis.launcher.core.prefs.FuelType
import com.centralis.launcher.core.prefs.ObdTransportType
import com.centralis.launcher.ui.CockpitViewModel
import com.centralis.launcher.ui.theme.LocalCentralisPalette
import com.centralis.launcher.ui.theme.automotiveCarbonModifier
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Centralis OBD2 Command Center — premium automotive instrument cluster for the Topway T100
 * (1280x720 landscape, Android 10, 2 GB RAM). All colors come from LocalCentralisPalette;
 * the only hardcoded color is the ELM327 terminal background. No infinite animations except
 * the subtle connection pulse while CONNECTING.
 */
@Composable
fun ObdCommandCenterScreen(viewModel: CockpitViewModel) {
    val palette = LocalCentralisPalette.current
    val obd by viewModel.obd2Manager.uiState.collectAsState()
    var subTab by remember { mutableIntStateOf(0) }

    val healthColor = when (obd.healthReport.overallStatus) {
        HealthStatus.EXCELLENT, HealthStatus.GOOD -> palette.accentEmerald
        HealthStatus.ATTENTION -> palette.accentAmber
        HealthStatus.CRITICAL -> palette.accentCrimson
    }
    // Badge counters only change when the underlying lists change, not on every telemetry tick.
    val alertCount by remember { derivedStateOf { obd.healthReport.alerts.size } }
    val dtcCount by remember { derivedStateOf { obd.dtcCodes.size } }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        CommandStrip(
            obd = obd,
            healthColor = healthColor,
            onHealthClick = { subTab = 1 },
            onToggleCsv = { viewModel.obd2Manager.toggleCsvLogging() }
        )
        SubNavigation(
            selected = subTab,
            alertCount = alertCount,
            dtcCount = dtcCount,
            onSelect = { subTab = it }
        )
        Box(modifier = Modifier.weight(1f)) {
            when (subTab) {
                0 -> LiveSensorsPane(obd, viewModel.obd2Manager.liveRpm)
                1 -> HealthAndAlertsPane(obd)
                2 -> DtcDiagnosticsPane(obd, viewModel)
                3 -> FuelAndEcoPane(obd, viewModel)
                else -> ScannerConnectionPane(obd, viewModel)
            }
        }
    }
}

/* ============================ TOP COMMAND STRIP ============================ */

@Composable
private fun CommandStrip(
    obd: ObdState,
    healthColor: Color,
    onHealthClick: () -> Unit,
    onToggleCsv: () -> Unit
) {
    val palette = LocalCentralisPalette.current
    val volts = obd.batteryVoltage
    val voltColor = when {
        volts <= 0f -> palette.textMuted
        volts < 11.8f || volts > 15.1f -> palette.accentCrimson
        volts < 12.4f -> palette.accentAmber
        else -> palette.accentEmerald
    }

    Box(modifier = Modifier.then(automotiveCarbonModifier(RoundedCornerShape(16.dp)))) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ConnectionDot(obd.status)
                    Text(
                        text = obd.deviceName.ifBlank { "Scanner OBD2 — ${obd.status.label}" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (obd.protocolName.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = palette.surfaceCard,
                            border = BorderStroke(1.dp, palette.rimHairline)
                        ) {
                            Text(
                                text = obd.protocolName,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.accentCyan,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .widthIn(max = 210.dp)
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                    // Battery voltage chip (ATRV)
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = palette.surfaceCard,
                        border = BorderStroke(1.dp, palette.rimHairline)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Bolt,
                                contentDescription = "Tensão da bateria",
                                tint = voltColor,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = if (volts > 0f) String.format(Locale.US, "%.1f V", volts) else "—",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = voltColor
                            )
                        }
                    }
                }
                Text(
                    text = buildString {
                        if (obd.vin.isNotBlank()) append("VIN ${obd.vin}  •  ")
                        append(friendlyObdStatus(obd.statusMessage).ifBlank { "Conecte na aba Scanner WF02H4 ou ative a simulação." })
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Health pill -> Saúde & Alertas tab
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = healthColor.copy(alpha = 0.16f),
                    modifier = Modifier.clickable(onClick = onHealthClick)
                ) {
                    Row(
                        modifier = Modifier.height(44.dp).padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Favorite,
                            contentDescription = "Saúde do veículo",
                            tint = healthColor,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Saúde ${obd.healthReport.overallScore}%",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = healthColor
                        )
                    }
                }

                // CSV logger toggle
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (obd.isCsvLogging) palette.accentCrimson.copy(alpha = 0.18f) else palette.surfaceElevated,
                    modifier = Modifier.clickable(onClick = onToggleCsv)
                ) {
                    Row(
                        modifier = Modifier.height(44.dp).padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FiberManualRecord,
                            contentDescription = "Gravar CSV",
                            tint = if (obd.isCsvLogging) palette.accentCrimson else palette.textMuted,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (obd.isCsvLogging) "Gravando" else "CSV",
                            style = MaterialTheme.typography.labelLarge,
                            color = palette.textPrimary
                        )
                    }
                }
            }
        }
    }
}

/** Status dot with a subtle alpha pulse ONLY while CONNECTING (no animation in other states). */
@Composable
private fun ConnectionDot(status: ObdConnectionStatus) {
    val palette = LocalCentralisPalette.current
    val color = when (status) {
        ObdConnectionStatus.CONNECTED, ObdConnectionStatus.SIMULATING -> palette.accentEmerald
        ObdConnectionStatus.CONNECTING -> palette.accentAmber
        ObdConnectionStatus.ERROR -> palette.accentCrimson
        ObdConnectionStatus.DISCONNECTED -> palette.textMuted
    }
    if (status == ObdConnectionStatus.CONNECTING) {
        val transition = rememberInfiniteTransition(label = "obdConnectingPulse")
        val alpha by transition.animateFloat(
            initialValue = 0.30f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 850, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "pulseAlpha"
        )
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color.copy(alpha = alpha))
        )
    } else {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color)
        )
    }
}

/* ============================ SUB-NAVIGATION ============================ */

@Composable
private fun SubNavigation(selected: Int, alertCount: Int, dtcCount: Int, onSelect: (Int) -> Unit) {
    val palette = LocalCentralisPalette.current
    val tabs = listOf(
        Triple("Ao vivo", Icons.Rounded.Speed, 0),
        Triple("Saúde", Icons.Rounded.Favorite, alertCount),
        Triple("Falhas", Icons.Rounded.ErrorOutline, dtcCount),
        Triple("Consumo", Icons.Rounded.LocalGasStation, 0),
        Triple("Scanner", Icons.Rounded.Wifi, 0)
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        tabs.forEachIndexed { idx, (label, icon, badge) ->
            val active = selected == idx
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (active) palette.accentCyan.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable { onSelect(idx) },
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (active) palette.accentCyan else palette.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = if (badge > 0) "$label ($badge)" else label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) palette.accentCyan else palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/* ============================ LIVE SENSORS PANE ============================ */

@Composable
private fun LiveSensorsPane(obd: ObdState, liveRpm: kotlinx.coroutines.flow.StateFlow<Int>? = null) {
    val palette = LocalCentralisPalette.current
    val coolantColor = when {
        obd.coolantTempC >= 105 -> palette.accentCrimson
        obd.coolantTempC >= 95 -> palette.accentAmber
        obd.coolantTempC in 1..59 -> palette.accentCyan
        obd.coolantTempC >= 60 -> palette.accentEmerald
        else -> palette.textMuted
    }
    val coolantPhase = when {
        obd.coolantTempC <= 0 -> "Sem leitura"
        obd.coolantTempC < 60 -> "Motor frio — evite giro alto"
        obd.coolantTempC < 95 -> "Temperatura ideal"
        obd.coolantTempC < 105 -> "Ventoinha ativa"
        else -> "ALERTA TÉRMICO!"
    }
    val rpmColor = when {
        obd.rpm >= 6000 -> palette.accentCrimson
        obd.rpm >= 4500 -> palette.accentAmber
        else -> palette.accentCyan
    }

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Primary instrument cluster: tachometer + speed/gear + coolant + instant fuel
        Column(
            modifier = Modifier
                .weight(0.30f)
                .fillMaxHeight()
                .then(automotiveCarbonModifier(RoundedCornerShape(22.dp), if (obd.rpm >= 4500) rpmColor else null))
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            TachometerCluster(obd, rpmColor, liveRpm)
            CoolantGaugeBlock(obd, coolantColor, coolantPhase)
            InstantFuelStrip(obd)
        }

        // Grouped sensor racks
        Row(
            modifier = Modifier
                .weight(0.70f)
                .fillMaxHeight(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SensorRack("TEMPERATURAS", palette.accentCyan, Modifier.weight(1f)) {
                SensorMeterRow(
                    label = "Motor (ECT)",
                    valueText = if (obd.coolantTempC > 0) "${obd.coolantTempC} °C" else "—",
                    fraction = ((obd.coolantTempC - 40f) / 75f).coerceIn(0f, 1f),
                    tint = coolantColor
                )
                SensorMeterRow(
                    label = "Ar Adm. (IAT)",
                    valueText = "${obd.intakeAirTempC} °C",
                    fraction = (obd.intakeAirTempC / 80f).coerceIn(0f, 1f),
                    tint = palette.textSecondary
                )
                SensorMeterRow(
                    label = "Óleo",
                    valueText = obd.oilTempC?.let { "$it °C" } ?: "—",
                    fraction = ((obd.oilTempC ?: 0) / 130f).coerceIn(0f, 1f),
                    tint = when {
                        obd.oilTempC == null -> palette.textMuted
                        obd.oilTempC >= 125 -> palette.accentCrimson
                        else -> palette.textSecondary
                    }
                )
                SensorMeterRow(
                    label = "Ambiente",
                    valueText = obd.ambientTempC?.let { "$it °C" } ?: "—",
                    fraction = (((obd.ambientTempC ?: 0) + 10f) / 60f).coerceIn(0f, 1f),
                    tint = if (obd.ambientTempC == null) palette.textMuted else palette.textSecondary
                )
                val cat = obd.catalystTempC
                SensorMeterRow(
                    label = "Catalisador",
                    valueText = cat?.let { "${it.roundToInt()} °C" } ?: "—",
                    fraction = ((cat ?: 0f) / 1000f).coerceIn(0f, 1f),
                    tint = when {
                        cat == null -> palette.textMuted
                        cat >= 920f -> palette.accentCrimson
                        else -> palette.accentAmber
                    }
                )
            }

            SensorRack("MISTURA", palette.accentEmerald, Modifier.weight(1f)) {
                CenteredTrimBarRow(
                    label = "STFT (curto)",
                    valueText = String.format(Locale.US, "%+.1f%%", obd.stftB1Percent),
                    trimPercent = obd.stftB1Percent,
                    tint = if (abs(obd.stftB1Percent) > 10f) palette.accentAmber else palette.accentEmerald
                )
                // The Fit GE6 ECU does not publish PID 0107: show "—" instead of a fake 0.0%.
                val ltftKnown = obd.supportedPidHexList.isEmpty() || "0107" in obd.supportedPidHexList
                CenteredTrimBarRow(
                    label = "LTFT (longo)",
                    valueText = if (ltftKnown) String.format(Locale.US, "%+.1f%%", obd.ltftB1Percent) else "— (ECU não informa)",
                    trimPercent = obd.ltftB1Percent,
                    tint = if (abs(obd.ltftB1Percent) > 12f) palette.accentAmber else palette.accentEmerald
                )
                val o2Label = when {
                    obd.lambdaEquivRatio != null && obd.o2VoltageB1S1 != null ->
                        String.format(Locale.US, "λ %.2f • %.2fV", obd.lambdaEquivRatio, obd.o2VoltageB1S1)
                    obd.lambdaEquivRatio != null ->
                        String.format(Locale.US, "λ %.2f", obd.lambdaEquivRatio)
                    obd.o2VoltageB1S1 != null ->
                        String.format(Locale.US, "%.2f V", obd.o2VoltageB1S1)
                    else -> "—"
                }
                SensorMeterRow(
                    label = "Sonda B1S1",
                    valueText = o2Label,
                    fraction = (obd.o2VoltageB1S1 ?: (obd.lambdaEquivRatio?.div(2f) ?: 0f)).coerceIn(0f, 1f),
                    tint = if (o2Label == "—") palette.textMuted else palette.accentCyan
                )
                SensorMeterRow(
                    label = "Sonda B1S2",
                    valueText = obd.o2VoltageB1S2?.let { String.format(Locale.US, "%.2f V", it) } ?: "—",
                    fraction = (obd.o2VoltageB1S2 ?: 0f).coerceIn(0f, 1f),
                    tint = if (obd.o2VoltageB1S2 == null) palette.textMuted else palette.accentCyan
                )
                SensorMeterRow(
                    label = "Etanol",
                    valueText = obd.ethanolPercent?.let { "${it.roundToInt()}%" } ?: "—",
                    fraction = ((obd.ethanolPercent ?: 0f) / 100f).coerceIn(0f, 1f),
                    tint = if (obd.ethanolPercent == null) palette.textMuted else palette.accentAmber
                )
                FuelSystemRow(obd)
            }

            SensorRack("ELÉTRICA", palette.accentAmber, Modifier.weight(1f)) {
                val batt = obd.batteryVoltage
                val battTint = when {
                    batt <= 0f -> palette.textMuted
                    batt < 11.8f || batt > 15.1f -> palette.accentCrimson
                    batt < 12.4f -> palette.accentAmber
                    else -> palette.accentEmerald
                }
                SensorMeterRow(
                    label = "Bateria (ATRV)",
                    valueText = if (batt > 0f) String.format(Locale.US, "%.1f V", batt) else "—",
                    fraction = ((batt - 11f) / 4f).coerceIn(0f, 1f),
                    tint = battTint
                )
                val ecu = obd.ecuVoltage
                SensorMeterRow(
                    label = "ECU (0142)",
                    valueText = ecu?.let { String.format(Locale.US, "%.1f V", it) } ?: "—",
                    fraction = (((ecu ?: 0f) - 11f) / 4f).coerceIn(0f, 1f),
                    tint = when {
                        ecu == null -> palette.textMuted
                        ecu in 12.2f..14.8f -> palette.accentEmerald
                        else -> palette.accentCrimson
                    }
                )
                val lvl = obd.fuelLevelPercent
                SensorMeterRow(
                    label = "Tanque",
                    valueText = lvl?.let { "${it.roundToInt()}%" } ?: "—",
                    fraction = ((lvl ?: 0f) / 100f).coerceIn(0f, 1f),
                    tint = when {
                        lvl == null -> palette.textMuted
                        lvl < 15f -> palette.accentCrimson
                        else -> palette.accentAmber
                    }
                )
                SensorMeterRow(
                    label = "Motor ligado",
                    valueText = if (obd.runTimeSeconds > 0) formatEngineClock(obd.runTimeSeconds) else "—",
                    fraction = (obd.runTimeSeconds / 3600f).coerceIn(0f, 1f),
                    tint = palette.textSecondary
                )
                SensorMeterRow(
                    label = "Pós-reset",
                    valueText = "${obd.distanceSinceClearKm} km",
                    fraction = (obd.distanceSinceClearKm / 1000f).coerceIn(0f, 1f),
                    tint = palette.textSecondary
                )
            }

            SensorRack("MOTOR", palette.accentCyan, Modifier.weight(1f)) {
                SensorMeterRow(
                    label = "Carga",
                    valueText = "${obd.engineLoadPercent}%",
                    fraction = (obd.engineLoadPercent / 100f).coerceIn(0f, 1f),
                    tint = palette.accentCyan
                )
                SensorMeterRow(
                    label = "Borboleta",
                    valueText = "${obd.throttlePercent}%",
                    fraction = (obd.throttlePercent / 100f).coerceIn(0f, 1f),
                    tint = palette.accentAmber
                )
                SensorMeterRow(
                    label = "MAP",
                    valueText = obd.mapKpa?.let { "$it kPa" } ?: "—",
                    fraction = ((obd.mapKpa ?: 0) / 110f).coerceIn(0f, 1f),
                    tint = if (obd.mapKpa == null) palette.textMuted else palette.accentCyan
                )
                SensorMeterRow(
                    label = "MAF",
                    valueText = obd.mafGramsPerSec?.let { String.format(Locale.US, "%.1f g/s", it) } ?: "—",
                    fraction = ((obd.mafGramsPerSec ?: 0f) / 50f).coerceIn(0f, 1f),
                    tint = if (obd.mafGramsPerSec == null) palette.textMuted else palette.accentCyan
                )
                SensorMeterRow(
                    label = "Avanço",
                    valueText = String.format(Locale.US, "%.1f°", obd.timingAdvanceDeg),
                    fraction = ((obd.timingAdvanceDeg + 10f) / 60f).coerceIn(0f, 1f),
                    tint = palette.accentCyan
                )
                SensorMeterRow(
                    label = "Baro",
                    valueText = obd.barometricKpa?.let { "$it kPa" } ?: "—",
                    fraction = ((obd.barometricKpa ?: 0) / 110f).coerceIn(0f, 1f),
                    tint = if (obd.barometricKpa == null) palette.textMuted else palette.textSecondary
                )
            }
        }
    }
}

@Composable
private fun TachometerCluster(obd: ObdState, rpmColor: Color, liveRpm: kotlinx.coroutines.flow.StateFlow<Int>? = null) {
    val palette = LocalCentralisPalette.current
    // Full-rate rpm, glided between samples and read only while drawing.
    val rpmFloat = androidx.compose.runtime.remember(liveRpm) {
        liveRpm?.let { f -> kotlinx.coroutines.flow.MutableStateFlow(f.value.toFloat()) }
    }
    if (liveRpm != null && rpmFloat != null) {
        androidx.compose.runtime.LaunchedEffect(liveRpm) { liveRpm.collect { rpmFloat.value = it.toFloat() } }
    }
    val needle = rpmFloat?.let { com.centralis.launcher.ui.common.rememberSmoothedLive(it, glideMs = 90) }
    val rpmDigits = rpmFloat?.let { com.centralis.launcher.ui.common.rememberLiveInt(it, 0.1f) }
    Box(
        modifier = Modifier.size(196.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val radius = size.minDimension / 2f - 10.dp.toPx()
            val stroke = 11.dp.toPx()

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(rpmColor.copy(alpha = 0.14f), Color.Transparent),
                    center = Offset(cx, cy),
                    radius = radius
                )
            )

            // 44 graduated ticks with 6000-7000 RPM redline
            val totalTicks = 44
            for (i in 0..totalTicks) {
                val norm = i / totalTicks.toFloat()
                val angleDeg = 135f + 270f * norm
                val rad = Math.toRadians(angleDeg.toDouble())
                val major = i % 6 == 0
                val inRedline = norm >= (6000f / 7000f)
                val innerR = radius - (if (major) 15.dp.toPx() else 9.dp.toPx())
                val outerR = radius - 1.dp.toPx()
                val p1 = Offset(cx + cos(rad).toFloat() * innerR, cy + sin(rad).toFloat() * innerR)
                val p2 = Offset(cx + cos(rad).toFloat() * outerR, cy + sin(rad).toFloat() * outerR)
                drawLine(
                    color = when {
                        inRedline -> palette.accentCrimson.copy(alpha = 0.85f)
                        major -> palette.textSecondary.copy(alpha = 0.7f)
                        else -> palette.rimHairline
                    },
                    start = p1,
                    end = p2,
                    strokeWidth = if (major) 2.2.dp.toPx() else 1.2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            val arcInset = 18.dp.toPx()
            val arcSize = Size(size.width - arcInset * 2f, size.height - arcInset * 2f)
            drawArc(
                color = palette.rimHairline.copy(alpha = 0.45f),
                startAngle = 135f,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = Offset(arcInset, arcInset),
                size = arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round)
            )

            val frac = ((needle?.value ?: obd.rpm.toFloat()) / 7000f).coerceIn(0f, 1f)
            if (frac > 0.01f) {
                drawArc(
                    brush = Brush.sweepGradient(
                        0.0f to palette.accentCyan,
                        0.55f to palette.accentAmber,
                        0.85f to palette.accentCrimson,
                        1.0f to palette.accentCrimson
                    ),
                    startAngle = 135f,
                    sweepAngle = 270f * frac,
                    useCenter = false,
                    topLeft = Offset(arcInset, arcInset),
                    size = arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round)
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "${rpmDigits?.value?.times(10) ?: obd.rpm}",
                style = MaterialTheme.typography.displayMedium,
                fontSize = 48.sp,
                color = palette.textPrimary
            )
            Text(
                text = "rpm",
                style = MaterialTheme.typography.labelLarge,
                color = palette.textSecondary
            )
            Spacer(modifier = Modifier.height(2.dp))
            val gear = if (obd.estimatedGear == "--") "—" else obd.estimatedGear
            Text(
                text = "${obd.speedKmh} km/h • $gear",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = palette.accentCyan
            )
        }
    }
}

@Composable
private fun CoolantGaugeBlock(obd: ObdState, coolantColor: Color, coolantPhase: String) {
    val palette = LocalCentralisPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(coolantColor.copy(alpha = 0.12f))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Thermostat, contentDescription = null, tint = coolantColor, modifier = Modifier.size(18.dp))
                Column {
                    Text("Temperatura do motor", style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
                    Text(coolantPhase, style = MaterialTheme.typography.labelSmall, color = coolantColor, fontWeight = FontWeight.SemiBold)
                }
            }
            Text(
                text = if (obd.coolantTempC > 0) "${obd.coolantTempC} °C" else "—",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = coolantColor
            )
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
        ) {
            val barY = size.height / 2f
            drawLine(
                brush = Brush.horizontalGradient(
                    0.0f to palette.accentCyan,
                    0.45f to palette.accentEmerald,
                    0.78f to palette.accentAmber,
                    1.0f to palette.accentCrimson
                ),
                start = Offset(0f, barY),
                end = Offset(size.width, barY),
                strokeWidth = 6.dp.toPx(),
                cap = StrokeCap.Round
            )
            val normT = ((obd.coolantTempC - 40f) / (115f - 40f)).coerceIn(0f, 1f)
            val markerX = normT * size.width
            drawCircle(palette.textPrimary, radius = 5.dp.toPx(), center = Offset(markerX, barY))
        }
    }
}

@Composable
private fun InstantFuelStrip(obd: ObdState) {
    val palette = LocalCentralisPalette.current
    val fm = obd.fuelMetrics
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.surfaceElevated)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text("Instantâneo", style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
            Text(
                text = when {
                    fm.instantKmPerLiter > 0f -> String.format(Locale.US, "%.1f km/L", fm.instantKmPerLiter)
                    fm.instantLitersPerHour > 0.005f -> String.format(Locale.US, "%.2f L/h", fm.instantLitersPerHour)
                    else -> "—"
                },
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = palette.accentEmerald
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text("Média da viagem", style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
            Text(
                text = if (fm.tripAvgKmPerLiter > 0f) String.format(Locale.US, "%.1f km/L", fm.tripAvgKmPerLiter) else "—",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary
            )
        }
    }
}

@Composable
private fun FuelSystemRow(obd: ObdState) {
    val palette = LocalCentralisPalette.current
    val tint = if (obd.fuelSystemHasFault) palette.accentCrimson else palette.accentEmerald
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(tint.copy(alpha = 0.10f))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Malha", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
            Text(
                text = obd.fuelSystemStatusLabel,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.End
            )
        }
        if (obd.isDecelFuelCut) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = palette.accentEmerald.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, palette.accentEmerald.copy(alpha = 0.5f))
            ) {
                Text(
                    text = "Corte DFCO • 0 L/h",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = palette.accentEmerald,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    }
}

/* ============================ SHARED METER COMPONENTS ============================ */

@Composable
private fun SensorRack(
    title: String,
    accent: Color,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .then(automotiveCarbonModifier(RoundedCornerShape(20.dp)))
            .padding(horizontal = 13.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            letterSpacing = 1.1.sp,
            color = accent,
            fontWeight = FontWeight.Bold
        )
        content()
    }
}

@Composable
private fun SensorMeterRow(
    label: String,
    valueText: String,
    fraction: Float,
    tint: Color
) {
    val palette = LocalCentralisPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(CircleShape)
                .background(palette.rimHairline.copy(alpha = 0.55f))
        ) {
            if (fraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(tint)
                )
            }
        }
    }
}

@Composable
private fun CenteredTrimBarRow(
    label: String,
    valueText: String,
    trimPercent: Float,
    tint: Color
) {
    val palette = LocalCentralisPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = tint,
                maxLines = 1
            )
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
        ) {
            val midX = size.width / 2f
            val y = size.height / 2f
            drawLine(
                color = palette.rimHairline.copy(alpha = 0.6f),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 5.dp.toPx(),
                cap = StrokeCap.Round
            )
            val norm = (trimPercent / 25f).coerceIn(-1f, 1f)
            val endX = midX + norm * (size.width / 2f)
            drawLine(
                color = tint,
                start = Offset(midX, y),
                end = Offset(endX, y),
                strokeWidth = 5.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(palette.textSecondary.copy(alpha = 0.7f), radius = 2.5.dp.toPx(), center = Offset(midX, y))
        }
    }
}

private fun formatEngineClock(seconds: Int): String =
    String.format(Locale.US, "%02d:%02d", seconds / 3600, (seconds % 3600) / 60)

/* ============================ HEALTH & ALERTS PANE ============================ */

@Composable
private fun HealthAndAlertsPane(obd: ObdState) {
    val palette = LocalCentralisPalette.current
    val report = obd.healthReport
    val scoreColor = when (report.overallStatus) {
        HealthStatus.EXCELLENT, HealthStatus.GOOD -> palette.accentEmerald
        HealthStatus.ATTENTION -> palette.accentAmber
        HealthStatus.CRITICAL -> palette.accentCrimson
    }

    Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(
            modifier = Modifier
                .weight(0.42f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = palette.surfaceElevated,
                border = BorderStroke(1.dp, scoreColor.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .background(scoreColor.copy(alpha = 0.16f))
                            .border(3.dp, scoreColor, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("${report.overallScore}%", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = scoreColor)
                    }
                    Column {
                        Text("Saúde Geral: ${report.overallStatus.label}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                        Text(
                            text = if (report.alerts.isEmpty()) "Nenhum problema crítico ou anomalia detectada."
                            else "${report.alerts.size} alerta(s) ativo(s) exigindo atenção.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary
                        )
                    }
                }
            }

            obd.misfires?.let { cyls -> MisfireCard(cyls) }

            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(report.subsystems) { sub ->
                    val c = when (sub.status) {
                        HealthStatus.EXCELLENT, HealthStatus.GOOD -> palette.accentEmerald
                        HealthStatus.ATTENTION -> palette.accentAmber
                        HealthStatus.CRITICAL -> palette.accentCrimson
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = palette.surfaceElevated,
                        border = BorderStroke(1.dp, palette.rimHairline)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(sub.name, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                Text(sub.summary, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                            }
                            Text(sub.status.label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = c)
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .weight(0.58f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Alertas & Recomendações", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
            if (report.alerts.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = palette.accentEmerald.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, palette.accentEmerald.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = palette.accentEmerald)
                        Column {
                            Text("Tudo operando dentro dos parâmetros normais", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                            Text("Temperaturas, mistura (STFT/LTFT), alternador e sensores OK.", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                        }
                    }
                }
            } else {
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(report.alerts, key = { it.id }) { alert ->
                        val sevColor = when (alert.severity) {
                            HealthSeverity.CRITICAL -> palette.accentCrimson
                            HealthSeverity.WARNING -> palette.accentAmber
                            HealthSeverity.INFO -> palette.accentCyan
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = sevColor.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, sevColor.copy(alpha = 0.55f))
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = if (alert.severity == HealthSeverity.CRITICAL) Icons.Rounded.ErrorOutline else Icons.Rounded.WarningAmber,
                                        contentDescription = null,
                                        tint = sevColor,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(alert.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = sevColor)
                                }
                                Text(alert.detail, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                                Text("Ação: ${alert.action}", style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
                            }
                        }
                    }
                }
            }

            if (obd.readinessMonitors.isNotEmpty()) {
                Text("Monitores de Prontidão (PID 0101)", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.height(145.dp)
                ) {
                    items(obd.readinessMonitors) { mon ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = palette.surfaceElevated,
                            border = BorderStroke(1.dp, palette.rimHairline)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(mon.name, style = MaterialTheme.typography.labelSmall, color = palette.textPrimary, modifier = Modifier.weight(1f), maxLines = 1)
                                Text(
                                    text = when {
                                        !mon.supported -> "N/A"
                                        mon.complete -> "Pronto"
                                        else -> "Pendente"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = when {
                                        !mon.supported -> palette.textMuted
                                        mon.complete -> palette.accentEmerald
                                        else -> palette.accentAmber
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/* ============================ DTC DIAGNOSTICS PANE ============================ */

@Composable
private fun DtcDiagnosticsPane(obd: ObdState, viewModel: CockpitViewModel) {
    val palette = LocalCentralisPalette.current
    var showClearDialog by remember { mutableStateOf(false) }
    val canClear = !obd.isScanningDtcs && (obd.status == ObdConnectionStatus.CONNECTED || obd.status == ObdConnectionStatus.SIMULATING)
    val milColor = if (obd.milOn) palette.accentCrimson else palette.accentEmerald

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = milColor.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, milColor.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = if (obd.milOn) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = milColor,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = if (obd.milOn) "MIL ACESA" else "MIL APAGADA",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = milColor
                            )
                        }
                    }
                    Text(
                        text = if (obd.milOn) "${obd.distanceWithMilKm} km com a luz acesa • ${obd.distanceSinceClearKm} km desde a última limpeza"
                        else "${obd.distanceSinceClearKm} km desde a última limpeza de códigos",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = obd.lastDtcScanSummary.ifBlank {
                        "Modos 03 (confirmados), 07 (pendentes), 0A (permanentes) + Freeze Frame (02)."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = { viewModel.obd2Manager.readDtcs() },
                    enabled = !obd.isScanningDtcs,
                    modifier = Modifier.height(42.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accentCyan)
                ) {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = palette.ground, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (obd.isScanningDtcs) "Escaneando..." else "Ler DTC",
                        color = palette.ground,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                OutlinedButton(
                    onClick = { showClearDialog = true },
                    enabled = canClear,
                    modifier = Modifier.height(42.dp),
                    border = BorderStroke(1.dp, if (canClear) palette.accentCrimson else palette.rimHairline)
                ) {
                    Icon(
                        Icons.Rounded.DeleteSweep,
                        contentDescription = null,
                        tint = if (canClear) palette.accentCrimson else palette.textMuted,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Limpar",
                        color = if (canClear) palette.accentCrimson else palette.textMuted,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        if (obd.isScanningDtcs) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = palette.accentCyan,
                trackColor = palette.rimHairline
            )
        }

        Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (obd.dtcCodes.isEmpty()) {
                Surface(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    shape = RoundedCornerShape(16.dp),
                    color = palette.surfaceElevated,
                    border = BorderStroke(1.dp, palette.rimHairline)
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(20.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = palette.accentEmerald, modifier = Modifier.size(44.dp))
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = when {
                                obd.lastDtcScanSummary.isBlank() -> "Falhas (DTC) ainda não lidas"
                                obd.lastDtcScanSummary.contains("erro") -> "Leitura de falhas incompleta"
                                else -> "Nenhuma falha (DTC) encontrada na ECU"
                            },
                            style = MaterialTheme.typography.titleLarge,
                            color = palette.textPrimary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = obd.lastDtcScanSummary.ifBlank {
                                "Toque em \"Ler DTC\" para consultar a ECU nos modos 03, 07 e 0A."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(0.68f).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(obd.dtcCodes, key = { "${it.category.name}_${it.code}" }) { dtc ->
                        DtcItemCard(dtc)
                    }
                }
            }

            obd.freezeFrame?.let { ff ->
                Surface(
                    modifier = Modifier.weight(0.32f).fillMaxHeight(),
                    shape = RoundedCornerShape(16.dp),
                    color = palette.surfaceElevated,
                    border = BorderStroke(1.dp, palette.rimHairline)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Freeze Frame (Modo 02)", style = MaterialTheme.typography.titleMedium, color = palette.accentAmber)
                        Text("Condições no instante da falha ${ff.dtcCode.ifBlank { "(DTC não informado pela ECU)" }}:", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                        TripRow("RPM na falha", ff.rpm?.let { "$it RPM" } ?: "—")
                        TripRow("Velocidade", ff.speedKmh?.let { "$it km/h" } ?: "—")
                        TripRow("Temp. Motor", ff.coolantTempC?.let { "$it °C" } ?: "—")
                        TripRow("Carga Motor", ff.loadPercent?.let { "$it%" } ?: "—")
                    }
                }
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Limpar Códigos de Falha (Modo 04)?") },
            text = {
                Text(
                    "Esta ação apaga a luz de injeção (MIL) e os códigos confirmados/pendentes, " +
                        "mas também reinicia os Monitores de Prontidão (PID 0101) e apaga o Freeze Frame. " +
                        "Códigos Permanentes (Modo 0A) permanecem até a ECU confirmar o reparo em condução.\n\n" +
                        "Use com a ignição ligada e motor DESLIGADO (com o motor girando o pedido é bloqueado). " +
                        "Apagar não conserta a causa: se a falha persistir o código volta."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.obd2Manager.clearDtcs()
                        showClearDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accentCrimson)
                ) { Text("Confirmar Limpeza", color = palette.ground, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text("Cancelar") }
            }
        )
    }
}

@Composable
private fun DtcItemCard(dtc: DtcCode) {
    val palette = LocalCentralisPalette.current
    val sevColor = when (dtc.severity) {
        HealthSeverity.CRITICAL -> palette.accentCrimson
        HealthSeverity.WARNING -> palette.accentAmber
        HealthSeverity.INFO -> palette.accentCyan
    }
    val (catLabel, catColor) = when (dtc.category) {
        DtcCategory.CONFIRMED -> "Confirmado" to palette.accentAmber
        DtcCategory.PENDING -> "Pendente" to palette.accentCyan
        DtcCategory.PERMANENT -> "Permanente" to palette.accentCrimson
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = palette.surfaceElevated,
        border = BorderStroke(1.dp, palette.rimHairline)
    ) {
        Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            // Lateral severity stripe
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(sevColor)
            )
            Column(
                modifier = Modifier.weight(1f).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = dtc.code,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = sevColor
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = catColor.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, catColor.copy(alpha = 0.45f))
                        ) {
                            Text(
                                text = catLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = catColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(dtc.severity.label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = sevColor)
                }
                Text(
                    text = "${dtc.subsystem}: ${dtc.description}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = palette.textPrimary
                )
                Text(
                    text = "Recomendação: ${dtc.recommendation}",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary
                )
            }
        }
    }
}

/* ============================ FUEL & ECO PANE ============================ */

@Composable
private fun FuelAndEcoPane(obd: ObdState, viewModel: CockpitViewModel) {
    val palette = LocalCentralisPalette.current
    val settings by viewModel.settings.collectAsState()
    val fm = obd.fuelMetrics
    val live = obd.status == ObdConnectionStatus.CONNECTED || obd.status == ObdConnectionStatus.SIMULATING
    val costPerKm = if (fm.tripAvgKmPerLiter > 0f) settings.fuelPricePerLiter / fm.tripAvgKmPerLiter else null
    val ledger by viewModel.obd2Manager.fuelLedger.state.collectAsState()
    var showRefuel by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FuelBigCard(
                label = "INSTANTÂNEO",
                value = when {
                    fm.instantKmPerLiter > 0f -> String.format(Locale.US, "%.1f km/L", fm.instantKmPerLiter)
                    fm.instantLitersPerHour > 0.005f -> String.format(Locale.US, "%.2f L/h", fm.instantLitersPerHour)
                    else -> "—"
                },
                sub = if (fm.instantLitersPer100Km > 0f) {
                    String.format(Locale.US, "%.1f L/100km • %s", fm.instantLitersPer100Km, fm.calculationMethod)
                } else fm.calculationMethod,
                accent = palette.accentEmerald,
                modifier = Modifier.weight(1f)
            )
            FuelBigCard(
                label = "MÉDIA VIAGEM",
                value = if (fm.tripAvgKmPerLiter > 0f) String.format(Locale.US, "%.1f km/L", fm.tripAvgKmPerLiter) else "—",
                sub = String.format(Locale.US, "%.2f L gastos • R$ %.2f", fm.tripLitersUsed, fm.tripEstimatedCostBrl),
                accent = palette.accentCyan,
                modifier = Modifier.weight(1f)
            )
            FuelBigCard(
                label = "MÉDIA GERAL",
                value = if (fm.avgKmPerLiter > 0f) String.format(Locale.US, "%.1f km/L", fm.avgKmPerLiter) else "—",
                sub = String.format(Locale.US, "%.0f km • %.1f L desde %s", fm.avgDistanceKm, fm.avgLitersUsed,
                    java.text.SimpleDateFormat("dd/MM", Locale.US).format(java.util.Date(if (fm.avgSinceMs > 0L) fm.avgSinceMs else System.currentTimeMillis()))),
                accent = palette.accentCyan,
                modifier = Modifier.weight(1f)
            )
            FuelBigCard(
                label = "CUSTO POR KM",
                value = costPerKm?.let { String.format(Locale.US, "R$ %.2f", it) } ?: "—",
                sub = String.format(Locale.US, "R$ %.2f/L • %s", settings.fuelPricePerLiter, settings.fuelType.label),
                accent = palette.accentAmber,
                modifier = Modifier.weight(1f)
            )
            FuelBigCard(
                label = "AUTONOMIA EST.",
                value = fm.estimatedRangeKm?.let { "$it km" } ?: "—",
                sub = "Tanque ${settings.tankCapacityLiters.toInt()}L • Nível ${obd.fuelLevelPercent?.roundToInt() ?: "—"}%",
                accent = palette.accentCyan,
                modifier = Modifier.weight(1f)
            )
        }

        Surface(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = palette.surfaceElevated,
            border = BorderStroke(1.dp, palette.rimHairline)
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.LocalGasStation, contentDescription = null, tint = palette.accentEmerald)
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("Eco-Drive ${fm.ecoScore}/100", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                                EcoDriveBadge(ecoScore = fm.ecoScore, live = live)
                            }
                            Text(
                                "Motor ${String.format(Locale.US, "%.3f", settings.engineDisplacementL)}L • Tanque ${settings.tankCapacityLiters.toInt()}L • Preço R$ ${String.format(Locale.US, "%.2f", settings.fuelPricePerLiter)}/L",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                viewModel.setEngineDisplacementL(1.339f)
                                viewModel.setTankCapacityLiters(47f)
                            },
                            border = BorderStroke(1.dp, palette.accentCyan)
                        ) { Text("Preset Fit 1.4 LX", color = palette.accentCyan) }
                        OutlinedButton(
                            onClick = { viewModel.obd2Manager.resetTripFuel() },
                            border = BorderStroke(1.dp, palette.rimHairline)
                        ) { Text("Zerar viagem", color = palette.textPrimary) }
                        OutlinedButton(
                            onClick = { viewModel.obd2Manager.resetAverageFuel() },
                            border = BorderStroke(1.dp, palette.rimHairline)
                        ) { Text("Zerar média geral", color = palette.textPrimary) }
                    }
                }

                LinearProgressIndicator(drawStopIndicator = {}, gapSize = 0.dp, 
                    progress = { (fm.ecoScore / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                    color = when {
                        fm.ecoScore >= 75 -> palette.accentEmerald
                        fm.ecoScore >= 50 -> palette.accentAmber
                        else -> palette.accentCrimson
                    },
                    trackColor = palette.rimHairline
                )

                RefuelSummary(ledger, settings.fuelType, onRegister = { showRefuel = true }, onPickFuel = { viewModel.setFuelType(it) })
                val quality by viewModel.obd2Manager.fuelQuality.state.collectAsState()
                FuelQualityRow(quality)
            }
        }
    }

    if (showRefuel) {
        RefuelSheet(
            prompt = null,
            ledger = ledger,
            defaultFuel = ledger.history.firstOrNull()?.fuel ?: PumpFuel.GASOLINA,
            tankLiters = settings.tankCapacityLiters,
                fallbackPrice = settings.fuelPricePerLiter.toDouble(),
            onDismiss = { showRefuel = false },
            onSave = { l, f, full, price ->
                showRefuel = false
                viewModel.registerRefuel(l, f, full, price, null)
            }
        )
    }
}

@Composable
private fun FuelQualityRow(q: com.centralis.launcher.core.obd.FuelQualityState) {
    val palette = LocalCentralisPalette.current
    val color = when (q.verdict) {
        com.centralis.launcher.core.obd.FuelVerdict.NORMAL -> palette.accentEmerald
        com.centralis.launcher.core.obd.FuelVerdict.SUSPECT -> palette.accentCrimson
        else -> palette.textSecondary
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Qualidade do combustível: ${q.verdict.label}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = color)
        Text(q.detail, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary, maxLines = 2)
    }
}

/** What the fill-up log knows: real km/L, calibration and the flex blend in the tank. */
@Composable
private fun RefuelSummary(
    ledger: FuelLedgerState,
    fuelType: FuelType,
    onRegister: () -> Unit,
    onPickFuel: (FuelType) -> Unit
) {
    val palette = LocalCentralisPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val blend = ledger.ethanolFraction
            Text(
                text = when {
                    blend == null -> "No tanque: ${fuelType.label} (registre um abastecimento para medir a mistura)"
                    blend < 0.05 -> "No tanque: gasolina C (E30)"
                    blend > 0.95 -> "No tanque: etanol hidratado"
                    else -> "No tanque: ${(blend * 100).roundToInt()}% etanol / ${(100 - blend * 100).roundToInt()}% gasolina"
                },
                style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary
            )
            Text(
                text = listOfNotNull(
                    ledger.lastRealKmPerLiter?.let { String.format(Locale.US, "Último tanque real: %.1f km/L", it) },
                    if (ledger.calibrationSamples > 0)
                        String.format(Locale.US, "Calibração x%.2f (%d tanques)", ledger.calibrationFactor, ledger.calibrationSamples)
                    else "Encha o tanque 2x seguidas para calibrar",
                    String.format(Locale.US, "%.1f L desde o último tanque cheio", ledger.litersSinceFull * ledger.calibrationFactor)
                ).joinToString(" • "),
                style = MaterialTheme.typography.labelSmall, color = palette.textSecondary
            )
            if (ledger.ethanolFraction == null) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                    listOf(FuelType.GASOLINE, FuelType.ETHANOL, FuelType.FLEX_50).forEach { ft ->
                        val active = fuelType == ft
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) palette.accentEmerald.copy(alpha = 0.2f) else palette.surfaceCard)
                                .border(1.dp, if (active) palette.accentEmerald else palette.rimHairline, RoundedCornerShape(8.dp))
                                .clickable { onPickFuel(ft) }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) { Text(ft.label, style = MaterialTheme.typography.labelSmall, color = if (active) palette.accentEmerald else palette.textPrimary) }
                    }
                }
            }
        }
        Button(onClick = onRegister, colors = ButtonDefaults.buttonColors(containerColor = palette.accentEmerald)) {
            Icon(Icons.Rounded.LocalGasStation, contentDescription = null, tint = LocalCentralisPalette.current.onAccent)
            Spacer(Modifier.width(6.dp))
            Text("Registrar abastecimento", color = LocalCentralisPalette.current.onAccent, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun RefuelDialog(
    defaultPrice: Float,
    onDismiss: () -> Unit,
    onSave: (liters: Double, fuel: PumpFuel, fullTank: Boolean, price: Double?) -> Unit
) {
    val palette = LocalCentralisPalette.current
    var litersText by remember { mutableStateOf("") }
    var priceText by remember { mutableStateOf("") }
    var fuel by remember { mutableStateOf(PumpFuel.GASOLINA) }
    var full by remember { mutableStateOf(true) }
    val liters = litersText.replace(',', '.').toDoubleOrNull()?.takeIf { it in 1.0..80.0 }
    val price = priceText.replace(',', '.').toDoubleOrNull()?.takeIf { it in 1.0..20.0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Abastecimento") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PumpFuel.entries.forEach { f ->
                        val active = fuel == f
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) palette.accentEmerald.copy(alpha = 0.2f) else palette.surfaceCard)
                                .border(1.dp, if (active) palette.accentEmerald else palette.rimHairline, RoundedCornerShape(10.dp))
                                .clickable { fuel = f }
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                        ) { Text(f.label, color = if (active) palette.accentEmerald else palette.textPrimary) }
                    }
                }
                OutlinedTextField(
                    value = litersText, onValueChange = { litersText = it.filter { c -> c.isDigit() || c == ',' || c == '.' }.take(5) },
                    label = { Text("Litros colocados") }, singleLine = true, suffix = { Text("L") },
                    keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal)
                )
                OutlinedTextField(
                    value = priceText, onValueChange = { priceText = it.filter { c -> c.isDigit() || c == ',' || c == '.' }.take(5) },
                    label = { Text("Preço por litro (opcional)") }, singleLine = true,
                    placeholder = { Text(String.format(Locale.US, "%.2f", defaultPrice)) },
                    keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal)
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { full = !full }) {
                    androidx.compose.material3.Checkbox(checked = full, onCheckedChange = { full = it })
                    Text("Completei o tanque (até o gatilho desarmar)", color = palette.textPrimary)
                }
                Text(
                    "Com o tanque cheio duas vezes seguidas a Centralis mede o consumo real e corrige o cálculo do scanner.",
                    style = MaterialTheme.typography.labelSmall, color = palette.textSecondary
                )
            }
        },
        confirmButton = {
            TextButton(enabled = liters != null, onClick = { onSave(liters!!, fuel, full, price) }) { Text("Salvar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

/** Per-cylinder misfire counters (Mode 06): one bar per cylinder, the odd one out stands out. */
@Composable
private fun MisfireCard(cyls: List<com.centralis.launcher.core.obd.CylinderMisfire>) {
    val palette = LocalCentralisPalette.current
    Surface(shape = RoundedCornerShape(14.dp), color = palette.surfaceElevated, border = BorderStroke(1.dp, palette.rimHairline)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Falhas de combustão por cilindro", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = palette.textPrimary)
            if (cyls.isEmpty()) {
                Text("A ECU não publica os contadores (Modo 06).", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                return@Column
            }
            val counts = cyls.map { (it.currentCycle ?: 0).coerceAtLeast(it.average10Cycles ?: 0) }
            val maxC = (counts.maxOrNull() ?: 0).coerceAtLeast(10)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                cyls.forEachIndexed { i, c ->
                    val n = counts[i]
                    val color = when {
                        n >= 60 -> palette.accentCrimson
                        n >= 15 -> palette.accentAmber
                        else -> palette.accentEmerald
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        LinearProgressIndicator(drawStopIndicator = {}, gapSize = 0.dp, 
                            progress = { (n.toFloat() / maxC).coerceIn(0.02f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                            color = color, trackColor = palette.rimHairline
                        )
                        Text("C${c.cylinder}: $n", style = MaterialTheme.typography.labelMedium, color = color)
                    }
                }
            }
            Text("Ciclo atual e média dos últimos 10 ciclos. Zero em todos é o normal.", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
        }
    }
}

@Composable
private fun EcoDriveBadge(ecoScore: Int, live: Boolean) {
    val palette = LocalCentralisPalette.current
    val (label, color) = when {
        !live -> "Sem leitura" to palette.textMuted
        ecoScore >= 85 -> "Condução Econômica" to palette.accentEmerald
        ecoScore >= 60 -> "Condução Moderada" to palette.accentAmber
        else -> "Condução Pesada" to palette.accentCrimson
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.15f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.5f))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun FuelBigCard(
    label: String,
    value: String,
    sub: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val palette = LocalCentralisPalette.current
    Surface(
        modifier = modifier.height(124.dp),
        shape = RoundedCornerShape(16.dp),
        color = palette.surfaceElevated,
        border = BorderStroke(1.dp, palette.rimHairline)
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
            Text(value, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/* ============================ SCANNER CONNECTION PANE ============================ */

@Composable
private fun ScannerConnectionPane(obd: ObdState, viewModel: CockpitViewModel) {
    val palette = LocalCentralisPalette.current
    val settings by viewModel.settings.collectAsState()
    var wifiHost by remember(settings.obdWifiHost) { mutableStateOf(settings.obdWifiHost) }
    var wifiPort by remember(settings.obdWifiPort) { mutableStateOf(settings.obdWifiPort.toString()) }
    var rawCmd by remember { mutableStateOf("") }
    val consoleListState = rememberLazyListState()

    // Refresh SSID/gateway hints when entering the Scanner pane.
    LaunchedEffect(Unit) { viewModel.obd2Manager.refreshWifiHint() }
    // Auto-scroll the terminal to the latest console line.
    LaunchedEffect(obd.protocolConsole.size) {
        if (obd.protocolConsole.isNotEmpty()) {
            consoleListState.animateScrollToItem(obd.protocolConsole.size - 1)
        }
    }

    val isAuto = wifiHost.isBlank() || wifiHost.equals("auto", ignoreCase = true)
    val wifiActive = obd.transportType == ObdTransportType.WIFI
    val wifiBusy = wifiActive && (obd.status == ObdConnectionStatus.CONNECTED || obd.status == ObdConnectionStatus.CONNECTING)
    val btBusy = obd.transportType != ObdTransportType.WIFI &&
        (obd.status == ObdConnectionStatus.CONNECTED || obd.status == ObdConnectionStatus.CONNECTING)

    val (guideText, guideColor) = when {
        obd.status == ObdConnectionStatus.ERROR && wifiActive ->
            friendlyObdStatus(obd.statusMessage).ifBlank { "Falha na conexão Wi-Fi." } to palette.accentCrimson
        obd.status == ObdConnectionStatus.CONNECTING && wifiActive ->
            obd.statusMessage.ifBlank { "Conectando ao scanner…" } to palette.accentAmber
        obd.status == ObdConnectionStatus.CONNECTED && wifiActive ->
            "Conectado ao scanner via Wi-Fi." to palette.accentEmerald
        obd.status == ObdConnectionStatus.SIMULATING ->
            "Simulação ativa — desative no card Modo Demo para usar o Wi-Fi." to palette.accentAmber
        else ->
            "Conecte a central ao Wi-Fi do scanner e toque em Conectar — o IP é detectado sozinho." to palette.textSecondary
    }

    Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        // Left: Wi-Fi WF02H4 + Demo/Simulation
        Column(
            modifier = Modifier
                .weight(0.30f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Wi-Fi card
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = palette.surfaceElevated,
                border = BorderStroke(1.dp, palette.rimHairline)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.Wifi, contentDescription = null, tint = palette.accentCyan, modifier = Modifier.size(18.dp))
                            Text("Wi-Fi WF02H4", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                        }
                        if (wifiActive) {
                            Text(
                                text = obd.status.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = when (obd.status) {
                                    ObdConnectionStatus.CONNECTED -> palette.accentEmerald
                                    ObdConnectionStatus.CONNECTING -> palette.accentAmber
                                    ObdConnectionStatus.ERROR -> palette.accentCrimson
                                    else -> palette.textMuted
                                }
                            )
                        }
                    }
                    Text(
                        text = "Rede: ${obd.wifiSsidHint.ifBlank { "—" }} • Gateway: ${obd.wifiGatewayHint.ifBlank { "—" }}",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SelectChip(
                            label = "Automático",
                            selected = isAuto,
                            accent = palette.accentEmerald,
                            icon = Icons.Rounded.AutoAwesome,
                            onClick = { wifiHost = "auto" }
                        )
                        SelectChip(
                            label = "192.168.0.10",
                            selected = !isAuto && wifiHost == "192.168.0.10",
                            accent = palette.accentCyan,
                            onClick = { wifiHost = "192.168.0.10"; wifiPort = "35000" }
                        )
                        SelectChip(
                            label = "192.168.4.1",
                            selected = !isAuto && wifiHost == "192.168.4.1",
                            accent = palette.accentCyan,
                            onClick = { wifiHost = "192.168.4.1"; wifiPort = "35000" }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = if (isAuto) "" else wifiHost,
                            onValueChange = { wifiHost = it },
                            label = { Text("IP") },
                            placeholder = { Text("auto — detecta pelo gateway", style = MaterialTheme.typography.labelSmall) },
                            singleLine = true,
                            modifier = Modifier.weight(1.5f)
                        )
                        OutlinedTextField(
                            value = wifiPort,
                            onValueChange = { wifiPort = it },
                            label = { Text("Porta") },
                            singleLine = true,
                            modifier = Modifier.weight(0.7f)
                        )
                    }
                    Button(
                        onClick = {
                            if (wifiBusy) {
                                viewModel.obd2Manager.stop()
                            } else {
                                viewModel.obd2Manager.connectWifi(wifiHost.ifBlank { "auto" }, wifiPort.toIntOrNull() ?: 35000)
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(42.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (wifiBusy) palette.accentCrimson.copy(alpha = 0.18f) else palette.accentCyan
                        )
                    ) {
                        Text(
                            text = if (wifiBusy) "Desconectar" else "Conectar",
                            color = if (wifiBusy) palette.accentCrimson else palette.ground,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = guideText,
                        style = MaterialTheme.typography.labelSmall,
                        color = guideColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Demo / Simulation card
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = palette.surfaceElevated,
                border = BorderStroke(1.dp, palette.rimHairline)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = palette.accentAmber, modifier = Modifier.size(18.dp))
                            Text("Modo Demo", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                        }
                        if (obd.status == ObdConnectionStatus.SIMULATING) {
                            Button(
                                onClick = { viewModel.obd2Manager.toggleSimulatedFault() },
                                modifier = Modifier.height(30.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (obd.simulatedFaultActive) palette.accentCrimson.copy(alpha = 0.18f) else palette.surfaceCard
                                )
                            ) {
                                Text(
                                    text = if (obd.simulatedFaultActive) "Falha Ativa" else "Simular Falha",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (obd.simulatedFaultActive) palette.accentCrimson else palette.accentAmber
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Switch(
                            checked = settings.obdSimulationMode,
                            onCheckedChange = { viewModel.setObdSimulation(it) }
                        )
                        Text(
                            text = "Simulação Honda Fit 1.4 LX",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Text(
                        text = "ECU virtual para testar o painel sem scanner.",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted
                    )
                }
            }
        }

        // Middle: Bluetooth BLE + SPP unified device list
        Surface(
            modifier = Modifier.weight(0.32f).fillMaxHeight(),
            shape = RoundedCornerShape(14.dp),
            color = palette.surfaceElevated,
            border = BorderStroke(1.dp, palette.rimHairline)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Bluetooth, contentDescription = null, tint = palette.accentCyan, modifier = Modifier.size(18.dp))
                        Text("Bluetooth", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (btBusy) {
                            OutlinedButton(
                                onClick = { viewModel.obd2Manager.stop() },
                                modifier = Modifier.height(30.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                border = BorderStroke(1.dp, palette.accentCrimson.copy(alpha = 0.6f))
                            ) { Text("Desconectar", style = MaterialTheme.typography.labelSmall, color = palette.accentCrimson) }
                        }
                        Button(
                            onClick = { viewModel.obd2Manager.startBleScan() },
                            enabled = !obd.isBleScanning,
                            modifier = Modifier.height(30.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceCard)
                        ) {
                            Text(
                                text = if (obd.isBleScanning) "Escaneando…" else "Scan BLE",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.accentCyan
                            )
                        }
                        Button(
                            onClick = { viewModel.obd2Manager.refreshPairedDevices() },
                            modifier = Modifier.height(30.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceCard)
                        ) { Text("Pareados", style = MaterialTheme.typography.labelSmall, color = palette.textPrimary) }
                    }
                }

                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (settings.obdBleAddress.isNotBlank() &&
                        obd.status != ObdConnectionStatus.CONNECTED &&
                        obd.status != ObdConnectionStatus.CONNECTING
                    ) {
                        item(key = "reconnect_ble_${settings.obdBleAddress}") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.accentCyan.copy(alpha = 0.14f))
                                    .border(1.dp, palette.accentCyan.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                                    .clickable { viewModel.obd2Manager.connectBle(settings.obdBleAddress) }
                                    .padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Reconectar BLE salvo",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.accentCyan
                                    )
                                    Text(
                                        settings.obdBleAddress,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = palette.textSecondary
                                    )
                                }
                                Text("Conectar", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = palette.accentCyan)
                            }
                        }
                    }
                    items(obd.scannedBleDevices, key = { "ble_${it.address}" }) { dev ->
                        ObdDeviceRow(dev = dev, onConnect = { viewModel.obd2Manager.connectBle(dev.address) })
                    }
                    items(obd.pairedClassicDevices, key = { "bt_${it.address}" }) { dev ->
                        ObdDeviceRow(dev = dev, onConnect = { viewModel.obd2Manager.connectClassic(dev.address) })
                    }
                    if (obd.scannedBleDevices.isEmpty() && obd.pairedClassicDevices.isEmpty() && !obd.isBleScanning) {
                        item(key = "empty_hint") {
                            Text(
                                text = "Toque em Scan BLE para procurar o V02H4, ou em Pareados para listar dispositivos SPP.",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textMuted,
                                modifier = Modifier.padding(8.dp)
                            )
                        }
                    }
                }
            }
        }

        // Right: Protocol selector + ELM327 terminal
        Column(
            modifier = Modifier.weight(0.38f).fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = palette.surfaceElevated,
                border = BorderStroke(1.dp, palette.rimHairline)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Tune, contentDescription = null, tint = palette.accentCyan, modifier = Modifier.size(18.dp))
                        Text("Protocolo OBD", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SelectChip(
                            label = "Auto (ATSP0)",
                            selected = settings.obdProtocolCode == "0",
                            accent = palette.accentEmerald,
                            onClick = { viewModel.setObdProtocolCode("0") }
                        )
                        SelectChip(
                            label = "Honda Fit CAN 11/500 (ATSP6)",
                            selected = settings.obdProtocolCode == "6",
                            accent = palette.accentEmerald,
                            onClick = { viewModel.setObdProtocolCode("6") }
                        )
                        SelectChip(
                            label = "CAN 29/500 (ATSP7)",
                            selected = settings.obdProtocolCode == "7",
                            accent = palette.accentEmerald,
                            onClick = { viewModel.setObdProtocolCode("7") }
                        )
                    }
                    Text(
                        text = "Aplicado na próxima conexão • O Fit 2013 usa CAN 11/500 (ATSP6).",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Surface(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = palette.surfaceElevated,
                border = BorderStroke(1.dp, palette.rimHairline)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.Terminal, contentDescription = null, tint = palette.accentEmerald, modifier = Modifier.size(18.dp))
                            Text("Terminal ELM327", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                        }
                        Text("${obd.protocolConsole.size} linhas", style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("ATRV", "ATDP", "0100", "0105", "0902").forEach { quick ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(palette.surfaceCard)
                                    .border(1.dp, palette.rimHairline, RoundedCornerShape(6.dp))
                                    .clickable { viewModel.obd2Manager.sendRawCommand(quick) }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(quick, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = palette.accentCyan)
                            }
                        }
                    }

                    LazyColumn(
                        state = consoleListState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF05070B))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(obd.protocolConsole) { line ->
                            val lineColor = when {
                                line.contains("ERRO") || line.contains("ERROR") -> palette.accentCrimson
                                line.contains("RECONNECT") || line.contains("RETRY") || line.contains("WIFI_TRY") -> palette.accentAmber
                                else -> palette.accentEmerald
                            }
                            Text(
                                text = line,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = lineColor
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = rawCmd,
                            onValueChange = { rawCmd = it },
                            placeholder = { Text("Ex: ATRV, 010C, ATSP7") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = {
                                viewModel.obd2Manager.sendRawCommand(rawCmd)
                                rawCmd = ""
                            }),
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                viewModel.obd2Manager.sendRawCommand(rawCmd)
                                rawCmd = ""
                            },
                            modifier = Modifier.height(56.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = palette.accentEmerald)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Enviar", tint = palette.ground)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectChip(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    icon: ImageVector? = null
) {
    val palette = LocalCentralisPalette.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) accent.copy(alpha = 0.18f) else palette.surfaceCard)
            .border(1.dp, if (selected) accent else palette.rimHairline, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) accent else palette.textMuted,
                    modifier = Modifier.size(11.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) accent else palette.textSecondary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ObdDeviceRow(dev: ObdDeviceInfo, onConnect: () -> Unit) {
    val palette = LocalCentralisPalette.current
    val looksObd = listOf("OBD", "ELM", "WF02", "V02", "V-LINK", "VGATE", "KONNWEI").any { dev.name.contains(it, ignoreCase = true) }
    val typeColor = if (dev.isBle) palette.accentCyan else palette.accentEmerald
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(palette.surfaceCard)
            .border(1.dp, if (looksObd) palette.accentCyan.copy(alpha = 0.45f) else palette.rimHairline, RoundedCornerShape(10.dp))
            .clickable(onClick = onConnect)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = dev.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (looksObd) palette.accentCyan else palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = dev.address,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = palette.textMuted
            )
        }
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = typeColor.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, typeColor.copy(alpha = 0.45f))
        ) {
            Text(
                text = if (dev.isBle) "BLE" else "SPP",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = typeColor,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
        if (dev.isBle && dev.rssi != 0) {
            Spacer(modifier = Modifier.width(8.dp))
            RssiBars(rssi = dev.rssi)
            Spacer(modifier = Modifier.width(4.dp))
            Text("${dev.rssi} dBm", style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
        }
    }
}

/** Signal strength bars derived from RSSI: > -60 excellent, -60..-75 good, < -75 weak. */
@Composable
private fun RssiBars(rssi: Int) {
    val palette = LocalCentralisPalette.current
    val (bars, color) = when {
        rssi > -60 -> 4 to palette.accentEmerald
        rssi >= -75 -> 3 to palette.accentCyan
        else -> 2 to palette.accentAmber
    }
    Row(
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        for (i in 1..4) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height((4 + i * 3).dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(if (i <= bars) color else palette.rimHairline)
            )
        }
    }
}


/** Socket/GATT exception text is for logs; the driver gets a short Portuguese status. */
internal fun friendlyObdStatus(raw: String): String {
    val m = raw.lowercase()
    return when {
        m.isBlank() -> ""
        "econnrefused" in m || "failed to connect" in m || "connection refused" in m -> "Scanner não respondeu. Tentando reconectar…"
        "timeout" in m || "timed out" in m -> "Scanner sem resposta (tempo esgotado). Tentando de novo…"
        "gatt" in m || "status 133" in m || "status=133" in m -> "Bluetooth do scanner instável. Reconectando…"
        "no route" in m || "unreachable" in m || "network" in m && "exception" in m -> "Rede do scanner indisponível."
        "exception" in m || raw.length > 90 -> "Erro de comunicação com o scanner. Tentando reconectar…"
        else -> raw
    }
}
