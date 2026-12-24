package com.centralis.launcher.ui.vehicle

import com.centralis.launcher.ui.theme.onAccent
import com.centralis.launcher.ui.theme.CentralisSegmented
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.centralis.launcher.core.telemetry.SpeedSource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.centralis.launcher.core.obd.ObdConnectionStatus
import com.centralis.launcher.ui.CockpitViewModel
import com.centralis.launcher.ui.theme.LocalCentralisPalette
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun VehicleTelemetryScreen(viewModel: CockpitViewModel) {
    val palette = LocalCentralisPalette.current
    var selectedTab by remember { mutableIntStateOf(0) }
    // No "4x4 & Força-G": the Topway A133 has no accelerometer/gyroscope (dumpsys sensorservice: "No Sensors").
    val subTabs = listOf("Diagnóstico", "Computador de bordo", "Gráficos", "Áudio", "Manutenção")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 14.dp, end = 14.dp, bottom = 14.dp, top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        CentralisSegmented(
            labels = subTabs,
            selectedIndex = selectedTab,
            onSelect = { selectedTab = it },
            modifier = Modifier.fillMaxWidth()
        )

        Box(modifier = Modifier.weight(1f)) {
            when (selectedTab) {
                0 -> ObdCommandCenterScreen(viewModel)
                1 -> TripComputerPane(viewModel)
                2 -> TripChartPane(viewModel)
                3 -> AudioDspPane(viewModel)
                4 -> MaintenancePane(viewModel)
            }
        }
    }
}

@Composable
private fun DynamicsPane(viewModel: CockpitViewModel) {
    val palette = LocalCentralisPalette.current
    val dynamics by viewModel.dynamicsEngine.state.collectAsState()

    // Strict Low-RAM Sensor Lifecycle: only active while Dynamics tab is visible
    DisposableEffect(Unit) {
        viewModel.dynamicsEngine.start()
        onDispose { viewModel.dynamicsEngine.stop() }
    }

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 4x4 Pitch & Roll Horizon Inclinometer
        Surface(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            shape = RoundedCornerShape(18.dp),
            color = palette.surfaceElevated,
            border = BorderStroke(1.dp, palette.rimHairline)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Inclinômetro 4x4", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                    OutlinedButton(
                        onClick = { viewModel.dynamicsEngine.calibrateZero() },
                        border = BorderStroke(1.dp, palette.accentCyan)
                    ) {
                        Text("Calibrar Zero", color = palette.accentCyan)
                    }
                }

                Canvas(modifier = Modifier.size(210.dp)) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val r = size.minDimension / 2f - 8.dp.toPx()

                    drawCircle(color = palette.rimHairline, radius = r, style = Stroke(width = 3.dp.toPx()))
                    drawLine(palette.rimHairline, Offset(cx - r, cy), Offset(cx + r, cy), strokeWidth = 1.5f)
                    drawLine(palette.rimHairline, Offset(cx, cy - r), Offset(cx, cy + r), strokeWidth = 1.5f)

                    val pitchShift = (dynamics.pitchDeg / 45f) * (r * 0.55f)
                    rotate(degrees = dynamics.rollDeg, pivot = Offset(cx, cy)) {
                        drawLine(
                            color = palette.accentCyan,
                            start = Offset(cx - r * 0.78f, cy + pitchShift),
                            end = Offset(cx + r * 0.78f, cy + pitchShift),
                            strokeWidth = 6.dp.toPx()
                        )
                        drawCircle(
                            color = palette.accentAmber,
                            radius = 10.dp.toPx(),
                            center = Offset(cx, cy + pitchShift)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("INCLINAÇÃO (PITCH)", style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
                        Text(String.format(Locale.US, "%.1f°", dynamics.pitchDeg), style = MaterialTheme.typography.headlineMedium, color = palette.textPrimary)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("ROLAGEM (ROLL)", style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
                        Text(String.format(Locale.US, "%.1f°", dynamics.rollDeg), style = MaterialTheme.typography.headlineMedium, color = palette.textPrimary)
                    }
                }
            }
        }

        // 2D G-Force Meter
        Surface(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            shape = RoundedCornerShape(18.dp),
            color = palette.surfaceElevated,
            border = BorderStroke(1.dp, palette.rimHairline)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Radar Força-G", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                    OutlinedButton(
                        onClick = { viewModel.dynamicsEngine.resetPeakG() },
                        border = BorderStroke(1.dp, palette.rimHairline)
                    ) {
                        Text("Zerar Pico", color = palette.textSecondary)
                    }
                }

                Canvas(modifier = Modifier.size(210.dp)) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val maxR = size.minDimension / 2f - 8.dp.toPx()

                    listOf(0.33f, 0.66f, 1f).forEach { frac ->
                        drawCircle(
                            color = palette.rimHairline,
                            radius = maxR * frac,
                            style = Stroke(width = 1.5.dp.toPx())
                        )
                    }

                    dynamics.trail.forEachIndexed { idx, s ->
                        val alpha = ((idx + 1).toFloat() / dynamics.trail.size.coerceAtLeast(1)) * 0.5f
                        val px = cx + (s.lateralG.coerceIn(-1.5f, 1.5f) / 1.5f) * maxR
                        val py = cy + (s.longitudinalG.coerceIn(-1.5f, 1.5f) / 1.5f) * maxR
                        drawCircle(color = palette.accentEmerald.copy(alpha = alpha), radius = 4.dp.toPx(), center = Offset(px, py))
                    }

                    val curX = cx + (dynamics.lateralG.coerceIn(-1.5f, 1.5f) / 1.5f) * maxR
                    val curY = cy + (dynamics.longitudinalG.coerceIn(-1.5f, 1.5f) / 1.5f) * maxR
                    drawCircle(color = palette.accentEmerald, radius = 10.dp.toPx(), center = Offset(curX, curY))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("LATERAL", style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
                        Text(String.format(Locale.US, "%.2f G", dynamics.lateralG), style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("LONGITUDINAL", style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
                        Text(String.format(Locale.US, "%.2f G", dynamics.longitudinalG), style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("PICO", style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
                        Text(String.format(Locale.US, "%.2f G", dynamics.peakTotalG), style = MaterialTheme.typography.titleLarge, color = palette.accentAmber)
                    }
                }
            }
        }
    }
}

@Composable
private fun TripComputerPane(viewModel: CockpitViewModel) {
    val palette = LocalCentralisPalette.current
    val telemetry by viewModel.telemetryEngine.state.collectAsState()
    val obd by viewModel.obd2Manager.uiState.collectAsState()
    val obdActive = obd.status == ObdConnectionStatus.CONNECTED || obd.status == ObdConnectionStatus.SIMULATING
    val fm = obd.fuelMetrics
    val br = Locale("pt", "BR")

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(modifier = Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(
                Triple("Viagem A", telemetry.tripA) { viewModel.telemetryEngine.resetTripA() },
                Triple("Viagem B", telemetry.tripB) { viewModel.telemetryEngine.resetTripB() }
            ).forEach { (title, trip, onReset) ->
                Surface(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    shape = RoundedCornerShape(18.dp),
                    color = palette.surfaceElevated,
                    border = BorderStroke(1.dp, palette.rimHairline)
                ) {
                    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                            OutlinedButton(onClick = onReset, border = BorderStroke(1.dp, palette.rimHairline)) {
                                Text("Zerar", color = palette.accentCyan)
                            }
                        }
                        StatGrid(
                            listOf(
                                "Distância" to String.format(br, "%.1f km", trip.distanceKm),
                                "Velocidade média" to "${trip.avgSpeedKmh.roundToInt()} km/h",
                                "Velocidade máxima" to "${trip.maxSpeedKmh.roundToInt()} km/h",
                                "Consumo médio" to when {
                                    obdActive && fm.tripAvgKmPerLiter > 0f -> String.format(br, "%.1f km/L", fm.tripAvgKmPerLiter)
                                    obdActive -> String.format(br, "%.2f L/h", fm.instantLitersPerHour)
                                    else -> "—"
                                },
                                "Em movimento" to formatDuration(trip.movingSeconds),
                                "Parado" to formatDuration(trip.idleSeconds)
                            ),
                            Modifier.weight(1f)
                        )
                    }
                }
            }
            PerformanceCard(viewModel, Modifier.weight(1f).fillMaxHeight())
        }

        // Shared numbers in one tidy line instead of squeezed into every card.
        Surface(shape = RoundedCornerShape(14.dp), color = palette.surfaceElevated, border = BorderStroke(1.dp, palette.rimHairline)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                FooterStat("Combustível gasto", if (obdActive) String.format(br, "%.2f L", fm.tripLitersUsed) else "—")
                FooterStat("Custo", if (obdActive) String.format(br, "R$ %.2f", fm.tripEstimatedCostBrl) else "—")
                FooterStat("Autonomia", fm.estimatedRangeKm?.let { "~$it km" } ?: "—")
                FooterStat("Hodômetro", if (telemetry.odometerCalibrated) String.format(br, "%,.0f km", telemetry.odometerKm) else "não calibrado")
            }
        }
    }
}

private fun formatDuration(sec: Long): String = when {
    sec >= 3600 -> "${sec / 3600} h ${(sec % 3600) / 60} min"
    sec >= 60 -> "${sec / 60} min"
    else -> "$sec s"
}

/** 2-column grid of tiles: small label on top, big value below (one fact per tile, never wraps). */
@Composable
private fun StatGrid(items: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    val palette = LocalCentralisPalette.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(2).forEach { row ->
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (label, value) ->
                    Column(
                        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(12.dp))
                            .background(palette.surfaceCard).padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(label, style = MaterialTheme.typography.labelMedium, color = palette.textSecondary, maxLines = 1)
                        Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary, maxLines = 1)
                    }
                }
                if (row.size == 1) Box(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun FooterStat(label: String, value: String) {
    val palette = LocalCentralisPalette.current
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = palette.textPrimary, maxLines = 1)
    }
}

@Composable
internal fun TripRow(label: String, value: String) {
    val palette = LocalCentralisPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(palette.surfaceCard)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = palette.textPrimary)
    }
}

@Composable
private fun AudioDspPane(viewModel: CockpitViewModel) {
    // Hardware audio processor (MCU) controls live in HardwareAudioPane.kt.
    HardwareAudioPane(viewModel)
}

@Composable
private fun MaintenancePane(viewModel: CockpitViewModel) {
    val palette = LocalCentralisPalette.current
    val items by viewModel.maintenanceRepo.items.collectAsState()
    val telemetry by viewModel.telemetryEngine.state.collectAsState()
    val odo = telemetry.odometerKm
    // null = closed; "" = odometer calibration; otherwise the id of the item being registered.
    var dialogFor by remember { mutableStateOf<String?>(null) }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = palette.surfaceElevated,
            border = BorderStroke(1.dp, if (telemetry.odometerCalibrated) palette.rimHairline else palette.accentAmber)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Hodômetro do Veículo", style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
                    Text(
                        if (telemetry.odometerCalibrated) formatKm(odo, decimals = true) else "Não calibrado",
                        style = MaterialTheme.typography.headlineMedium,
                        color = if (telemetry.odometerCalibrated) palette.textPrimary else palette.accentAmber
                    )
                    Text(
                        text = when {
                            !telemetry.odometerCalibrated -> "Digite o km do painel uma vez; depois ele conta sozinho"
                            telemetry.odometerSource == SpeedSource.ECU_CAN -> "Contando pelo sensor de velocidade da ECU (ELM327)"
                            telemetry.odometerSource == SpeedSource.GNSS_GPS -> "Contando pelo GPS (scanner OBD desconectado)"
                            else -> "Aguardando movimento"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                }
                Button(
                    onClick = { dialogFor = "" },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accentCyan)
                ) {
                    Text(
                        if (telemetry.odometerCalibrated) "Ajustar km" else "Calibrar",
                        color = LocalCentralisPalette.current.onAccent,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(items, key = { it.id }) { item ->
                val rem = item.remainingKm(odo)
                val days = item.remainingDays()
                val frac = item.progressFraction(odo)
                val overdue = item.isKnown && (rem <= 0 || (days != null && days < 0))
                val soon = item.isKnown && !overdue && (rem <= 1000 || (days != null && days <= 30))
                val statusColor = when {
                    !item.isKnown || !telemetry.odometerCalibrated -> palette.textMuted
                    overdue -> palette.accentCrimson
                    soon -> palette.accentAmber
                    else -> palette.accentEmerald
                }
                val interval = formatKm(item.intervalKm.toDouble(), decimals = false) +
                    if (item.intervalMonths > 0) " ou ${item.intervalMonths} meses" else ""
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = palette.surfaceElevated,
                    border = BorderStroke(1.dp, palette.rimHairline)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(item.title, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                            if (item.isKnown) {
                                LinearProgressIndicator(drawStopIndicator = {}, gapSize = 0.dp, 
                                    progress = { frac.coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth(0.85f)
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp)),
                                    color = statusColor,
                                    trackColor = palette.rimHairline
                                )
                            }
                            Text(
                                text = when {
                                    !item.isKnown -> "Última vez desconhecida • a cada $interval"
                                    !telemetry.odometerCalibrated -> "Calibre o hodômetro para calcular • a cada $interval"
                                    rem <= 0 -> "VENCIDO há ${formatKm(-rem, decimals = false)}"
                                    days != null && days < 0 -> "VENCIDO por tempo há ${-days} dias"
                                    else -> "Faltam ${formatKm(rem, decimals = false)}" +
                                        (days?.let { " ou $it dias" } ?: "") + " • a cada $interval"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = statusColor
                            )
                            if (item.note.isNotBlank()) {
                                Text(item.note, style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
                            }
                        }
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(
                                onClick = { viewModel.maintenanceRepo.markCompleted(item.id, odo) },
                                enabled = telemetry.odometerCalibrated,
                                colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceCard)
                            ) { Text("Feito hoje", color = palette.accentEmerald) }
                            OutlinedButton(
                                onClick = { dialogFor = item.id },
                                border = BorderStroke(1.dp, palette.rimHairline)
                            ) { Text(if (item.isKnown) "Corrigir km" else "Informar km", color = palette.textPrimary) }
                        }
                    }
                }
            }
        }
    }

    val target = dialogFor
    if (target != null) {
        val item = items.firstOrNull { it.id == target }
        val initial = when {
            target.isEmpty() -> if (telemetry.odometerCalibrated) odo.roundToInt().toString() else ""
            item != null && item.isKnown -> item.lastServiceKm.roundToInt().toString()
            else -> ""
        }
        // Starts empty (typing over a prefilled value is error-prone on the car screen);
        // the current value is shown as the placeholder.
        var text by remember(target) { mutableStateOf("") }
        val value = text.toDoubleOrNull()
        AlertDialog(
            onDismissRequest = { dialogFor = null },
            title = {
                Text(if (target.isEmpty()) "Hodômetro do painel" else "Km da última vez: ${item?.title.orEmpty()}")
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (target.isEmpty()) "Digite o total mostrado no painel do Fit (não o trip A/B)."
                        else "Veja na nota da oficina ou na etiqueta do para-brisa.",
                        color = palette.textSecondary
                    )
                    OutlinedTextField(
                        value = text,
                        onValueChange = { v -> text = v.filter { it.isDigit() }.take(7) },
                        singleLine = true,
                        placeholder = { if (initial.isNotEmpty()) Text(initial) },
                        suffix = { Text("km") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = value != null,
                    onClick = {
                        val km = value ?: return@TextButton
                        if (target.isEmpty()) viewModel.setOdometerKm(km)
                        else viewModel.maintenanceRepo.setLastService(target, km)
                        dialogFor = null
                    }
                ) { Text("Salvar") }
            },
            dismissButton = { TextButton(onClick = { dialogFor = null }) { Text("Cancelar") } }
        )
    }
}

/** 41234.5 -> "41.234,5 km" (pt-BR grouping). */
private fun formatKm(km: Double, decimals: Boolean): String {
    val nf = java.text.NumberFormat.getNumberInstance(Locale("pt", "BR"))
    nf.maximumFractionDigits = if (decimals) 1 else 0
    nf.minimumFractionDigits = if (decimals) 1 else 0
    return nf.format(km) + " km"
}

@Composable
private fun PerformanceCard(viewModel: CockpitViewModel, modifier: Modifier) {
    val palette = LocalCentralisPalette.current
    val perf by viewModel.telemetryEngine.performance.state.collectAsState()
    fun fmt(v: Float?) = v?.let { String.format(Locale.US, "%.1f s", it) } ?: "—"
    Surface(modifier = modifier, shape = RoundedCornerShape(18.dp), color = palette.surfaceElevated, border = BorderStroke(1.dp, palette.rimHairline)) {
        Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text("Desempenho 0–100", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = palette.textPrimary)
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text(
                    when (perf.phase) {
                        com.centralis.launcher.core.telemetry.PerfPhase.RUNNING,
                        com.centralis.launcher.core.telemetry.PerfPhase.DONE -> String.format(Locale.US, "%.2f s", perf.elapsedSec)
                        else -> "${perf.speedKmh.roundToInt()} km/h"
                    },
                    fontSize = 40.sp, fontWeight = FontWeight.Bold,
                    color = if (perf.phase == com.centralis.launcher.core.telemetry.PerfPhase.DONE) palette.accentEmerald else palette.textPrimary
                )
                Text(perf.message, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
            }
            StatGrid(
                listOf(
                    "0–60 km/h" to fmt(perf.t0to60),
                    "Recorde 0–60" to fmt(perf.best0to60),
                    "0–100 km/h" to fmt(perf.t0to100),
                    "Recorde 0–100" to fmt(perf.best0to100)
                ),
                Modifier.height(150.dp)
            )
            val armed = perf.phase == com.centralis.launcher.core.telemetry.PerfPhase.ARMED ||
                perf.phase == com.centralis.launcher.core.telemetry.PerfPhase.RUNNING
            Button(
                onClick = { if (armed) viewModel.telemetryEngine.performance.cancel() else viewModel.telemetryEngine.performance.arm() },
                colors = ButtonDefaults.buttonColors(containerColor = if (armed) palette.surfaceCard else palette.accentCyan),
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                Text(if (armed) "Cancelar" else "Armar", color = if (armed) palette.textPrimary else LocalCentralisPalette.current.onAccent, fontWeight = FontWeight.Bold)
            }
            Text("Use só em local seguro e permitido. Medido pela velocidade da ECU.", style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
        }
    }
}
