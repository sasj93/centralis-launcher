package com.centralis.launcher.ui.home

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.centralis.launcher.core.media.NowPlayingKind
import com.centralis.launcher.core.prefs.SpeedUnit
import com.centralis.launcher.core.telemetry.SpeedAlertLevel
import com.centralis.launcher.ui.CockpitTab
import com.centralis.launcher.ui.CockpitViewModel
import com.centralis.launcher.ui.common.rememberLiveInt
import com.centralis.launcher.ui.common.rememberLiveIntFromInt
import com.centralis.launcher.ui.common.rememberSmoothedLive
import com.centralis.launcher.ui.theme.BrazilianSpeedLimitSign
import com.centralis.launcher.ui.theme.LocalCentralisPalette
import com.centralis.launcher.ui.theme.automotiveCarbonModifier
import com.centralis.launcher.ui.theme.onAccent
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Cockpit home, laid out like a car's instrument cluster: speed dial on the left, the car in the
 * middle, a second dial on the right (revs with the scanner on, a live compass without it), the
 * trip figures on a quiet strip underneath, and media + "where to next" at the bottom.
 * No map here: the map lives in its own tab.
 *
 * Every block collects only the handful of values it shows (mapped + distinctUntilChanged), and
 * needles/rings are read in the draw phase, so a sensor sample redraws a few pixels instead of
 * recomposing the screen. Surfaces are flat fills: no gradients, shadows or blur.
 */
@Composable
fun CockpitHomeScreen(viewModel: CockpitViewModel) {
    val palette = LocalCentralisPalette.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.ground)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ClusterStage(viewModel, Modifier.fillMaxWidth().weight(1f))
        Row(Modifier.fillMaxWidth().height(132.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            MediaDock(viewModel, Modifier.weight(0.62f).fillMaxHeight())
            NextCard(viewModel, Modifier.weight(0.38f).fillMaxHeight())
        }
    }
}

private val PT_BR = Locale("pt", "BR")
/** Tabular figures: digits keep their width, so a changing number does not jitter. */
private val Tabular = TextStyle(fontFeatureSettings = "tnum")
private val DIAL = 244.dp

private data class ClusterDemo(val active: Boolean, val speedKmh: Float)

// ====================================================================== stage

@Composable
private fun ClusterStage(viewModel: CockpitViewModel, modifier: Modifier = Modifier) {
    val palette = LocalCentralisPalette.current
    val settings by viewModel.settings.collectAsState()

    val alertFlow = remember { viewModel.telemetryEngine.state.map { it.speedAlertLevel }.distinctUntilChanged() }
    val alertLevel by alertFlow.collectAsState(initial = SpeedAlertLevel.NORMAL)
    val demo = ClusterDemo(false, 0f)

    val isMph = settings.speedUnit == SpeedUnit.MPH
    val mphFactor = if (isMph) 0.621371f else 1f
    val roadLimitKmh = settings.speedLimitKmh

    // Whole km/h only: the stage recomposes when the shown digits change, never per sensor sample.
    val liveKmh by rememberLiveInt(viewModel.telemetryEngine.liveSpeedKmh)
    val shownKmh = if (demo.active) demo.speedKmh.roundToInt() else liveKmh
    val isOverspeeding = shownKmh > roadLimitKmh + 3
    val speedAccent = when {
        isOverspeeding || alertLevel == SpeedAlertLevel.OVERSPEED -> palette.accentCrimson
        alertLevel == SpeedAlertLevel.WARNING -> palette.accentAmber
        else -> palette.accentCyan
    }

    Column(
        modifier = modifier
            .then(automotiveCarbonModifier(shape = RoundedCornerShape(28.dp), accentGlow = if (isOverspeeding) palette.accentCrimson else null))
            .padding(horizontal = 24.dp, vertical = 14.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
            // ---- speed
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                val liveNeedle = rememberSmoothedLive(viewModel.telemetryEngine.liveSpeedKmh)
                val demoNeedle by animateFloatAsState(demo.speedKmh, tween(120, easing = LinearEasing), label = "demoGauge")
                val demoActive = demo.active
                Box(Modifier.size(DIAL), contentAlignment = Alignment.Center) {
                    ArcDial(
                        value = { (if (demoActive) demoNeedle else liveNeedle.value) * mphFactor },
                        maxScale = if (isMph) 140f else 200f,
                        mark = roadLimitKmh * mphFactor,
                        accentColor = speedAccent,
                        trackColor = palette.rimHairline,
                        tickColor = palette.textMuted,
                        markColor = palette.accentCrimson,
                        modifier = Modifier.fillMaxSize()
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "${(shownKmh * mphFactor).roundToInt()}",
                            style = MaterialTheme.typography.displayLarge.merge(Tabular),
                            fontSize = 92.sp, lineHeight = 92.sp,
                            color = if (isOverspeeding) palette.accentCrimson else palette.textPrimary
                        )
                        Text(if (isMph) "mph" else "km/h", style = MaterialTheme.typography.titleMedium, color = palette.textSecondary)
                    }
                    // The road's limit sits in the opening of the dial, like on a real cluster.
                    Box(Modifier.align(Alignment.BottomCenter)) {
                        BrazilianSpeedLimitSign(limitKmh = roadLimitKmh, sizeDp = 48.dp, isOverspeeding = isOverspeeding)
                    }
                }
            }

            // ---- the car, with the road it is on
            Column(Modifier.weight(1.3f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Honda Fit",
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                    color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                // Coarse speed (wheel cadence): 5 km/h steps keep the stage from recomposing per sample.
                val stageSpeedFlow = remember {
                    viewModel.telemetryEngine.liveSpeedKmh.map { ((it / 5f).roundToInt() * 5).toFloat() }.distinctUntilChanged()
                }
                val stageSpeed by stageSpeedFlow.collectAsState(initial = 0f)
                HondaFitLiveStage(
                    speedKmh = if (demo.active) ((demo.speedKmh / 5f).roundToInt() * 5).toFloat() else stageSpeed,
                    isNight = palette.isDark,
                    accentColor = speedAccent,
                    modifier = Modifier.fillMaxWidth().weight(1f)
                )
                ClusterFootLine(viewModel)
            }

            // ---- revs or compass
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                SecondDial(viewModel, Modifier.size(DIAL))
            }
        }

        Box(Modifier.padding(top = 10.dp, bottom = 10.dp).fillMaxWidth().height(1.dp).background(palette.rimHairline))
        TripStrip(viewModel)
    }
}

/** One quiet line under the car: the next service when it is close, the odometer otherwise. */
@Composable
private fun ClusterFootLine(viewModel: CockpitViewModel) {
    val palette = LocalCentralisPalette.current
    val items by viewModel.maintenanceRepo.items.collectAsState()
    val odoFlow = remember {
        viewModel.telemetryEngine.state.map { (if (it.odometerCalibrated) it.odometerKm.roundToInt() else -1) }.distinctUntilChanged()
    }
    val odo by odoFlow.collectAsState(initial = -1)
    val due = if (odo < 0) null else items.filter { it.isKnown }
        .map { it to it.remainingKm(odo.toDouble()) }.minByOrNull { it.second }?.takeIf { it.second <= 1500 }
    val (text, color) = when {
        due != null && due.second <= 0 -> "${due.first.title}: vencida" to palette.accentCrimson
        due != null -> "${due.first.title} em ${String.format(PT_BR, "%,.0f", due.second)} km" to palette.accentAmber
        odo >= 0 -> String.format(PT_BR, "%,d km", odo) to palette.textSecondary
        else -> "" to palette.textMuted
    }
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium.merge(Tabular),
        color = color, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable { viewModel.selectTab(CockpitTab.VEHICLE) }
            .padding(horizontal = 12.dp, vertical = 2.dp)
    )
}

// ====================================================================== second dial

private data class EngineLine(val gear: String, val coolant: Int, val volts: Float)
private data class Heading(val fix: Boolean, val deg: Int, val cardinal: String, val sats: Int)

@Composable
private fun SecondDial(viewModel: CockpitViewModel, modifier: Modifier = Modifier) {
    val palette = LocalCentralisPalette.current
    val rpmStep by rememberLiveIntFromInt(viewModel.obd2Manager.liveRpm, step = 100)

    if (rpmStep > 0) {
        // ---- tachometer
        val rpmAnim by animateFloatAsState(rpmStep.toFloat(), tween(220, easing = LinearEasing), label = "rpm")
        val lineFlow = remember {
            viewModel.obd2Manager.uiState.map { o ->
                EngineLine(o.estimatedGear, o.coolantTempC, (((o.ecuVoltage ?: o.batteryVoltage) * 10).roundToInt() / 10f))
            }.distinctUntilChanged()
        }
        val line by lineFlow.collectAsState(initial = EngineLine("--", 0, 0f))
        val red = rpmStep >= 6000
        Box(modifier.clip(CircleShape).clickable { viewModel.selectTab(CockpitTab.VEHICLE) }, contentAlignment = Alignment.Center) {
            ArcDial(
                value = { rpmAnim }, maxScale = 7000f, mark = 6000f,
                accentColor = if (red) palette.accentCrimson else palette.accentAmber,
                trackColor = palette.rimHairline, tickColor = palette.textMuted, markColor = palette.accentCrimson,
                modifier = Modifier.fillMaxSize()
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = String.format(PT_BR, "%.1f", rpmStep / 1000f),
                    style = MaterialTheme.typography.displayLarge.merge(Tabular),
                    fontSize = 76.sp, lineHeight = 78.sp,
                    color = if (red) palette.accentCrimson else palette.textPrimary
                )
                Text("mil rpm", style = MaterialTheme.typography.titleMedium, color = palette.textSecondary)
                Text(
                    text = listOfNotNull(
                        line.coolant.takeIf { it > 0 }?.let { "$it °C" },
                        line.volts.takeIf { it > 0f }?.let { String.format(PT_BR, "%.1f V", it) }
                    ).joinToString("  •  "),
                    style = MaterialTheme.typography.labelLarge.merge(Tabular),
                    color = if (line.coolant >= 105) palette.accentAmber else palette.textSecondary
                )
            }
            if (line.gear != "--") Text(
                line.gear, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                color = palette.accentAmber, modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
        return
    }

    // ---- compass (GPS only): the ring turns, the notch on top is where the car points
    val headingFlow = remember {
        viewModel.telemetryEngine.state.map {
            Heading(it.hasGpsFix, ((it.bearingDeg / 3f).roundToInt() * 3).mod(360), it.cardinalDirection, it.satellitesUsed)
        }.distinctUntilChanged()
    }
    val h by headingFlow.collectAsState(initial = Heading(false, 0, "N", 0))
    // Shortest way round: 357° -> 3° turns 6°, not 354°.
    val turned = remember { mutableFloatStateOf(h.deg.toFloat()) }
    LaunchedEffect(h.deg) {
        var d = (h.deg - turned.floatValue) % 360f
        if (d > 180f) d -= 360f
        if (d < -180f) d += 360f
        turned.floatValue += d
    }
    val ring by animateFloatAsState(turned.floatValue, tween(450), label = "compass")
    val track = palette.rimHairline; val muted = palette.textMuted; val strong = palette.textSecondary
    val north = palette.accentCrimson; val notch = palette.accentCyan

    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 12.dp.toPx()
            val cx = size.width / 2f; val cy = size.height / 2f
            val r = size.minDimension / 2f - stroke / 2f - 2.dp.toPx()
            drawCircle(track, radius = r, center = Offset(cx, cy), style = Stroke(width = stroke))
            val outer = r - stroke / 2f - 5.dp.toPx()
            for (i in 0 until 24) {
                val cardinal = i % 6 == 0
                val rad = Math.toRadians((i * 15f - ring - 90f).toDouble())
                val c = cos(rad).toFloat(); val s = sin(rad).toFloat()
                val inner = outer - (if (i == 0) 16.dp else if (cardinal) 11.dp else 6.dp).toPx()
                drawLine(
                    color = if (i == 0) north else if (cardinal) strong else muted,
                    start = Offset(cx + inner * c, cy + inner * s), end = Offset(cx + outer * c, cy + outer * s),
                    strokeWidth = (if (i == 0) 4.dp else 2.dp).toPx(), cap = StrokeCap.Round
                )
            }
            // Fixed notch across the ring at 12 o'clock.
            drawLine(notch, Offset(cx, cy - r - stroke / 2f - 2.dp.toPx()), Offset(cx, cy - r + stroke / 2f + 3.dp.toPx()), strokeWidth = 5.dp.toPx(), cap = StrokeCap.Round)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                // Without a fix the last known heading stays, dimmed.
                text = when (h.cardinal.uppercase()) { "E" -> "L"; "SW" -> "SO"; "W" -> "O"; "NW" -> "NO"; else -> h.cardinal.uppercase() },
                style = MaterialTheme.typography.displayLarge,
                fontSize = 76.sp, lineHeight = 78.sp,
                color = if (h.fix) palette.textPrimary else palette.textMuted
            )
            Text(
                text = if (h.fix) "${h.deg}°" else "bússola",
                style = MaterialTheme.typography.titleMedium.merge(Tabular), color = palette.textSecondary
            )
            Text(
                text = when { !h.fix -> "Aguardando GPS"; h.sats > 0 -> "${h.sats} satélites"; else -> "GPS ativo" },
                style = MaterialTheme.typography.labelLarge, color = palette.accentCyan
            )
        }
    }
}

// ====================================================================== trip strip

private data class TripFigures(val distance: String, val time: String, val avg: String, val max: String)
private data class FuelFigure(val connected: Boolean, val rangeKm: Int?, val avgKmL: Float, val nowKmL: Float = 0f, val nowLph: Float = 0f)

@Composable
private fun TripStrip(viewModel: CockpitViewModel) {
    val palette = LocalCentralisPalette.current
    val tripFlow = remember {
        viewModel.telemetryEngine.state.map {
            val t = it.tripA
            TripFigures(
                distance = String.format(PT_BR, if (t.distanceKm < 100) "%.1f" else "%.0f", t.distanceKm),
                time = String.format(PT_BR, "%d:%02d", t.movingSeconds / 3600, (t.movingSeconds % 3600) / 60),
                // In the first minute the average is noise (and can pass the maximum).
                avg = if (t.movingSeconds < 60) "—" else minOf(t.avgSpeedKmh, t.maxSpeedKmh).roundToInt().toString(),
                max = t.maxSpeedKmh.roundToInt().toString()
            )
        }.distinctUntilChanged()
    }
    val trip by tripFlow.collectAsState(initial = TripFigures("0,0", "0:00", "0", "0"))
    val fuelFlow = remember {
        viewModel.obd2Manager.uiState.map { o ->
            val fm = o.fuelMetrics
            // The stored average (kept across drives); this drive's own until there is enough road.
            val avg = if (fm.avgKmPerLiter > 0f) fm.avgKmPerLiter else fm.tripAvgKmPerLiter
            FuelFigure(
                o.rpm > 0 || o.coolantTempC > 0, fm.estimatedRangeKm, (avg * 10).roundToInt() / 10f,
                (fm.instantKmPerLiter * 10).roundToInt() / 10f, (fm.instantLitersPerHour * 10).roundToInt() / 10f
            )
        }.distinctUntilChanged()
    }
    val fuel by fuelFlow.collectAsState(initial = FuelFigure(false, null, 0f))

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { viewModel.selectTab(CockpitTab.VEHICLE) },
        verticalAlignment = Alignment.CenterVertically
    ) {
        StripFigure(trip.distance, "km", "nesta viagem", Modifier.weight(1f))
        StripRule(palette.rimHairline)
        StripFigure(trip.time, "h", "em movimento", Modifier.weight(1f))
        StripRule(palette.rimHairline)
        StripFigure(trip.avg, "km/h", "média • máxima ${trip.max}", Modifier.weight(1f))
        StripRule(palette.rimHairline)
        val range = fuel.rangeKm
        // Like the car's trip computer: the stored average as the figure, what the engine is doing now beside it.
        val now = when {
            fuel.nowKmL > 0f -> String.format(PT_BR, "agora %.1f", fuel.nowKmL)
            fuel.nowLph > 0f -> String.format(PT_BR, "parado %.1f L/h", fuel.nowLph)
            else -> null
        }
        when {
            fuel.connected && fuel.avgKmL > 0f ->
                StripFigure(
                    String.format(PT_BR, "%.1f", fuel.avgKmL), "km/L",
                    listOfNotNull("média", now, range?.let { "tanque $it km" }).joinToString(" • "), Modifier.weight(1f)
                )
            fuel.connected && range != null ->
                StripFigure(range.toString(), "km", listOfNotNull("de autonomia", now).joinToString(" • "), Modifier.weight(1f))
            else -> StripFigure("—", "", "scanner do carro desligado", Modifier.weight(1f), dim = true)
        }
    }
}

@Composable
private fun StripRule(color: Color) {
    Box(Modifier.width(1.dp).height(44.dp).background(color))
}

@Composable
private fun StripFigure(value: String, unit: String, caption: String, modifier: Modifier = Modifier, dim: Boolean = false) {
    val palette = LocalCentralisPalette.current
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineLarge.merge(Tabular),
                fontSize = 38.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold,
                color = if (dim) palette.textMuted else palette.textPrimary, maxLines = 1
            )
            if (unit.isNotEmpty()) Text(
                text = unit, style = MaterialTheme.typography.titleMedium, color = palette.textSecondary,
                modifier = Modifier.padding(start = 6.dp, bottom = 6.dp)
            )
        }
        Text(caption, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

// ====================================================================== where to next

/** One button for the navigation app the driver chose in Settings. */
@Composable
private fun NextCard(viewModel: CockpitViewModel, modifier: Modifier = Modifier) {
    val palette = LocalCentralisPalette.current
    val settings by viewModel.settings.collectAsState()
    val navPkg = settings.navPackage
    val chosen = navPkg.isNotBlank() && !navPkg.startsWith("internal://")
    Row(
        modifier = modifier.then(automotiveCarbonModifier(RoundedCornerShape(24.dp))).padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        PlaceTile(
            label = if (chosen) viewModel.embeddedAppManager.getAppLabel(navPkg) else "Escolher app de navegação",
            icon = Icons.Rounded.Navigation,
            background = palette.accentCyan, tint = palette.onAccent, textColor = palette.onAccent,
            modifier = Modifier.weight(1f).fillMaxHeight()
        ) { viewModel.openSlotApp(com.centralis.launcher.core.embed.AppSlotCategory.NAVIGATION) }
    }
}

@Composable
private fun PlaceTile(label: String, icon: ImageVector, background: Color, tint: Color, textColor: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier = modifier.clip(RoundedCornerShape(18.dp)).background(background).clickable(onClick = onClick).padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(34.dp))
        Spacer(Modifier.height(8.dp))
        Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = textColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ====================================================================== media

@Composable
private fun MediaDock(viewModel: CockpitViewModel, modifier: Modifier = Modifier) {
    val palette = LocalCentralisPalette.current
    val np by viewModel.nowPlaying.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val npAccent = when (np.kind) {
        NowPlayingKind.RADIO, NowPlayingKind.WEB_RADIO -> palette.accentAmber
        NowPlayingKind.BT_PHONE -> palette.accentCyan
        else -> palette.accentEmerald
    }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val trackColor = palette.rimHairline
    // -1 = live source without position (radio): full bar while playing.
    val progress = if (np.progressPercent < 0) (if (np.isPlaying) 1f else 0f) else (np.progressPercent / 100f).coerceIn(0f, 1f)

    Row(
        modifier = modifier
            .then(automotiveCarbonModifier(RoundedCornerShape(24.dp)))
            // Progress as a single line along the bottom edge, drawn directly (no extra layout node).
            .drawBehind {
                val h = 4.dp.toPx()
                val inset = 24.dp.toPx()
                val w = size.width - inset * 2
                val y = size.height - h - 8.dp.toPx()
                drawRoundRect(trackColor, Offset(inset, y), Size(w, h), CornerRadius(h / 2))
                if (progress > 0f) drawRoundRect(npAccent, Offset(inset, y), Size(w * progress, h), CornerRadius(h / 2))
            }
            .padding(start = 12.dp, end = 16.dp, top = 10.dp, bottom = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Artwork + titles open the source (música / rádio / telefone)
        Row(
            modifier = Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(18.dp)).clickable { viewModel.nowPlayingOpen() },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier.size(96.dp).clip(RoundedCornerShape(18.dp)).background(npAccent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                when {
                    np.artworkUrl != null -> AsyncImage(
                        model = np.artworkUrl, contentDescription = np.title,
                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
                    )
                    np.artworkBitmap != null -> {
                        val bmp = remember(np.artworkBitmap) { np.artworkBitmap!!.asImageBitmap() }
                        Image(bitmap = bmp, contentDescription = np.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                    else -> Icon(
                        imageVector = when (np.kind) {
                            NowPlayingKind.RADIO, NowPlayingKind.WEB_RADIO -> Icons.Rounded.Radio
                            NowPlayingKind.BT_PHONE -> Icons.Rounded.PhoneAndroid
                            else -> Icons.Rounded.MusicNote
                        },
                        contentDescription = null, tint = npAccent, modifier = Modifier.size(44.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Text(
                    text = np.sourceLabel.ifBlank { "MÚSICA" },
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                    color = npAccent, maxLines = 1, overflow = TextOverflow.Ellipsis, letterSpacing = 0.8.sp
                )
                Text(
                    text = np.title,
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                    color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Text(np.subtitle, style = MaterialTheme.typography.bodyLarge, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        // Big controls; the whole circle is the touch target.
        val quiet = if (palette.isDark) palette.surfaceElevated else palette.surfaceRail
        DockMediaButton(Icons.Rounded.SkipPrevious, "Anterior", 64.dp, quiet, palette.textPrimary) {
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
            viewModel.nowPlayingPrevious()
        }
        DockMediaButton(
            if (np.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            if (np.isPlaying) "Pausar" else "Tocar", 80.dp, npAccent, palette.onAccent
        ) {
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
            viewModel.nowPlayingTogglePlay()
        }
        DockMediaButton(Icons.Rounded.SkipNext, "Próxima", 64.dp, quiet, palette.textPrimary) {
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
            viewModel.nowPlayingNext()
        }
    }
}

@Composable
private fun DockMediaButton(icon: ImageVector, description: String, size: Dp, background: Color, tint: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(size).clip(CircleShape).background(background).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(size * 0.5f))
    }
}

// ====================================================================== dial

/**
 * 270-degree arc dial: one track arc, one progress arc, ten quiet ticks and a red mark (road limit
 * or redline). Four kinds of primitives and no gradient, all in the draw phase.
 */
@Composable
private fun ArcDial(
    value: () -> Float,
    maxScale: Float,
    mark: Float,
    accentColor: Color,
    trackColor: Color,
    tickColor: Color,
    markColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val stroke = 12.dp.toPx()
        val cx = size.width / 2f
        val cy = size.height / 2f
        val r = size.minDimension / 2f - stroke / 2f - 2.dp.toPx()
        val topLeft = Offset(cx - r, cy - r)
        val arcSize = Size(r * 2f, r * 2f)

        drawArc(trackColor, 135f, 270f, false, topLeft, arcSize, style = Stroke(width = stroke, cap = StrokeCap.Round))

        val progress = (value() / maxScale).coerceIn(0f, 1f)
        if (progress > 0.004f) {
            drawArc(accentColor, 135f, 270f * progress, false, topLeft, arcSize, style = Stroke(width = stroke, cap = StrokeCap.Round))
        }

        // Quiet inner ticks every 10% of the scale
        val tickOuter = r - stroke / 2f - 5.dp.toPx()
        val tickInner = tickOuter - 6.dp.toPx()
        for (i in 0..10) {
            val rad = Math.toRadians((135f + 27f * i).toDouble())
            val c = cos(rad).toFloat()
            val s = sin(rad).toFloat()
            drawLine(tickColor, Offset(cx + tickInner * c, cy + tickInner * s), Offset(cx + tickOuter * c, cy + tickOuter * s), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        }

        // Mark across the arc
        if (mark > 0f && mark < maxScale) {
            val rad = Math.toRadians((135f + 270f * (mark / maxScale)).toDouble())
            val c = cos(rad).toFloat()
            val s = sin(rad).toFloat()
            val inner = r - stroke / 2f - 3.dp.toPx()
            val outer = r + stroke / 2f + 2.dp.toPx()
            drawLine(markColor, Offset(cx + inner * c, cy + inner * s), Offset(cx + outer * c, cy + outer * s), strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}
