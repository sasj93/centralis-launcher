package com.centralis.launcher.ui.embed

import com.centralis.launcher.ui.theme.onAccent
import android.widget.Toast
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import com.centralis.launcher.core.radio.StationCategory
import com.centralis.launcher.core.radio.RadioDirectory
import com.centralis.launcher.core.radio.DirectoryStation
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.rounded.Backspace
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.SettingsInputAntenna
import androidx.compose.material.icons.rounded.Traffic
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.SyncAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.centralis.launcher.core.embed.AppSlotCategory
import com.centralis.launcher.core.prefs.InternalSlotIds
import com.centralis.launcher.core.radio.RadioBand
import com.centralis.launcher.core.radio.RadioSourceMode
import com.centralis.launcher.core.radio.RadioState
import com.centralis.launcher.ui.CockpitTab
import com.centralis.launcher.ui.CockpitViewModel
import com.centralis.launcher.ui.theme.LocalCentralisPalette
import com.centralis.launcher.ui.theme.automotiveCarbonModifier
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun CarRadioScreen(viewModel: CockpitViewModel) {
    val settings by viewModel.settings.collectAsState()
    if (settings.radioPackage != InternalSlotIds.RADIO && settings.radioPackage.isNotBlank()) {
        ExternalAppStageHost(
            viewModel = viewModel,
            slotTitle = "Aplicativo de Rádio Embutido",
            packageName = settings.radioPackage,
            fallbackLabel = "Voltar ao Sintonizador Centralis",
            onFallbackToInternal = {
                viewModel.embeddedAppManager.assignSlot(AppSlotCategory.RADIO, InternalSlotIds.RADIO)
            }
        )
        return
    }

    val palette = LocalCentralisPalette.current
    val context = LocalContext.current
    val radio by viewModel.radioEngine.state.collectAsState()
    val engine = viewModel.radioEngine

    var showKeypad by remember { mutableStateOf(false) }
    var renameSlot by remember { mutableStateOf<Int?>(null) }

    val isHw = radio.sourceMode == RadioSourceMode.HARDWARE_FM_AM
    val isAm = isHw && radio.band.isAm
    val freqValue = if (isAm) radio.currentAmKhz.toFloat() else radio.currentFrequencyMhz
    val rangeMin = if (isAm) RadioBand.AM.minVal else 87.5f
    val rangeMax = if (isAm) RadioBand.AM.maxVal else 108.0f

    var dragValue by remember { mutableStateOf<Float?>(null) }
    var stationFilter by remember { mutableStateOf<StationCategory?>(null) }
    val shownFreq = dragValue ?: freqValue
    val shownName = engine.stationNameFor(isAm, shownFreq) ?: radio.currentStationName
    val directory = if (isAm) RadioDirectory.am else RadioDirectory.fm

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // ---------- Top Bar: Source / Band + tools ----------
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioBand.entries.forEach { b ->
                    SegmentPill(label = b.label, active = isHw && radio.band == b, enabled = radio.hardwareAvailable, tint = palette.accentAmber) {
                        engine.selectBand(b)
                    }
                }
                SegmentPill(label = "WEB", active = !isHw, enabled = true, tint = palette.accentCyan) {
                    engine.switchSourceMode(RadioSourceMode.WEB_STREAM)
                }
                Spacer(modifier = Modifier.width(4.dp))
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (radio.hardwareAvailable) palette.accentEmerald else palette.textMuted)
                )
                Text(
                    text = if (radio.hardwareAvailable) "Sintonizador do carro" else "Web Rádio",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.textSecondary,
                    maxLines = 1
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ToolPill("Auto-Scan", Icons.Rounded.Radar, palette.accentAmber, active = radio.isScanning, enabled = radio.hardwareAvailable) {
                    engine.toggleAutoScan()
                }
                ToolPill("Teclado", Icons.Rounded.Dialpad, palette.accentCyan) { showKeypad = true }
                ToolPill(if (radio.isLocMode) "LOC" else "DX", Icons.Rounded.SettingsInputAntenna, palette.accentCyan, active = radio.isLocMode, enabled = radio.hardwareAvailable) {
                    engine.toggleLoc()
                }
                ToolPill("EQ", Icons.Rounded.Equalizer, palette.textSecondary) { viewModel.selectTab(CockpitTab.SETTINGS) }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // ---------- Tuner deck ----------
            Column(
                modifier = Modifier
                    .weight(0.5f)
                    .fillMaxHeight()
                    .then(automotiveCarbonModifier(RoundedCornerShape(22.dp)))
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = shownName,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = palette.accentAmber,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val liveText = listOf(radio.rdsPsName, radio.rdsRadioText)
                        .filter { it.isNotBlank() && !it.equals(shownName, ignoreCase = true) }
                        .joinToString(" • ")
                    Text(
                        text = if (dragValue != null) "Sintonizando…" else liveText.ifBlank {
                            RadioDirectory.find(isAm, shownFreq)?.let { s -> s.category.label + if (s.locality.isNotBlank()) " • ${s.locality}" else "" } ?: radio.rdsText
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { showKeypad = true },
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (isAm) "${shownFreq.roundToInt()}" else String.format(Locale.US, "%.1f", shownFreq),
                            style = MaterialTheme.typography.displayLarge,
                            fontSize = 92.sp,
                            lineHeight = 92.sp,
                            color = palette.textPrimary
                        )
                        Text(
                            text = if (isAm) "kHz" else "MHz",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = palette.accentAmber,
                            modifier = Modifier.padding(bottom = 18.dp)
                        )
                    }
                    StatusBadgesRow(radio)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TunerCircleButton(Icons.Rounded.FastRewind, palette.textPrimary, "Anterior") { engine.seekPrev() }
                    TunerCircleButton(Icons.Rounded.Remove, palette.textPrimary, "Fina -") { engine.stepDown() }
                    Box(
                        modifier = Modifier
                            .size(88.dp)
                            .clip(CircleShape)
                            .background(if (radio.isPlaying) palette.accentAmber else palette.surfaceElevated)
                            .clickable { engine.togglePlayPause() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (radio.isPlaying) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                            contentDescription = "Ligar / Mudo",
                            tint = if (radio.isPlaying) palette.onAccent else palette.textSecondary,
                            modifier = Modifier.size(40.dp)
                        )
                    }
                    TunerCircleButton(Icons.Rounded.Add, palette.textPrimary, "Fina +") { engine.stepUp() }
                    TunerCircleButton(Icons.Rounded.FastForward, palette.textPrimary, "Próxima") { engine.seekNext() }
                }
                // Dial: needle follows the finger instantly; the tuner is updated (throttled) behind it.
                Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp)
                    ) {
                        val ticks = 40
                        val step = size.width / ticks
                        for (i in 0..ticks) {
                            val x = i * step
                            val major = i % 5 == 0
                            drawLine(
                                color = if (major) palette.textSecondary else palette.rimHairline,
                                start = Offset(x, size.height),
                                end = Offset(x, if (major) 8.dp.toPx() else 16.dp.toPx()),
                                strokeWidth = if (major) 2f else 1.2f,
                                cap = StrokeCap.Round
                            )
                        }
                        directory.forEach { st ->
                            val pn = (st.frequency - rangeMin) / (rangeMax - rangeMin)
                            if (pn in 0f..1f) {
                                drawCircle(
                                    color = palette.accentCyan.copy(alpha = 0.75f),
                                    radius = 2.6.dp.toPx(),
                                    center = Offset(pn * size.width, size.height - 2.6.dp.toPx())
                                )
                            }
                        }
                        val nx = ((shownFreq - rangeMin) / (rangeMax - rangeMin)).coerceIn(0f, 1f) * size.width
                        drawLine(palette.accentAmber.copy(alpha = 0.28f), Offset(nx, 0f), Offset(nx, size.height), 9.dp.toPx(), StrokeCap.Round)
                        drawLine(palette.accentAmber, Offset(nx, 0f), Offset(nx, size.height), 3.dp.toPx(), StrokeCap.Round)
                    }
                    Slider(
                        value = shownFreq.coerceIn(rangeMin, rangeMax),
                        onValueChange = { v ->
                            val snapped = if (isAm) ((v / 10f).roundToInt() * 10f) else ((v * 10f).roundToInt() / 10f)
                            if (snapped != dragValue) {
                                dragValue = snapped
                                engine.previewTune(snapped, commit = false)
                            }
                        },
                        onValueChangeFinished = {
                            dragValue?.let { engine.previewTune(it, commit = true) }
                            dragValue = null
                        },
                        valueRange = rangeMin..rangeMax,
                        colors = SliderDefaults.colors(
                            thumbColor = palette.accentAmber,
                            activeTrackColor = palette.accentAmber,
                            inactiveTrackColor = palette.rimHairline
                        ),
                        // Slim rail (the dial above carries the needle); the 44 dp box is the touch area.
                        track = { st ->
                            SliderDefaults.Track(
                                sliderState = st,
                                modifier = Modifier.height(6.dp),
                                colors = SliderDefaults.colors(
                                    activeTrackColor = palette.accentAmber,
                                    inactiveTrackColor = palette.rimHairline
                                ),
                                drawStopIndicator = null,
                                thumbTrackGapSize = 0.dp
                            )
                        },
                        modifier = Modifier.height(44.dp)
                    )
                }
            }

            // ---------- Station buttons ----------
            Column(
                modifier = Modifier
                    .weight(0.5f)
                    .fillMaxHeight()
                    .then(automotiveCarbonModifier(RoundedCornerShape(22.dp)))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (isAm) "Rádios AM" else com.centralis.launcher.core.OwnerDefaults.DIRECTORY_TITLE,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        color = palette.textPrimary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    if (!isAm) {
                        FilterChipSmall("Todas", stationFilter == null) { stationFilter = null }
                        StationCategory.entries.forEach { c ->
                            FilterChipSmall(c.label, stationFilter == c) { stationFilter = if (stationFilter == c) null else c }
                        }
                    }
                }
                val shown = remember(directory, stationFilter) {
                    if (stationFilter == null) directory else directory.filter { it.category == stationFilter }
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(shown, key = { it.id }) { st ->
                        val active = isHw && abs(st.frequency - shownFreq) < (if (isAm) 2.5f else 0.05f)
                        StationButton(st, active) { engine.tuneToStation(st) }
                    }
                }
            }
        }

        // ---------- Preset dock ----------
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(80.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            radio.presets.take(6).forEachIndexed { idx, station ->
                val active = abs(station.frequencyMhz - shownFreq) < (if (isAm) 2.5f else 0.05f)
                PresetBlade(
                    modifier = Modifier.weight(1f),
                    index = idx,
                    freqLabel = if (isAm) "${station.frequencyMhz.roundToInt()}" else String.format(Locale.US, "%.1f", station.frequencyMhz),
                    name = station.name,
                    active = active,
                    onTap = { engine.selectPresetSlot(idx) },
                    onLongPress = {
                        engine.saveCurrentToSlot(idx)
                        Toast.makeText(context, "Estação salva em ${radio.band.label} P${idx + 1}", Toast.LENGTH_SHORT).show()
                    },
                    onEdit = { renameSlot = idx }
                )
            }
        }
    }

    if (showKeypad) {
        FrequencyKeypadDialog(
            isAm = isAm,
            onDismiss = { showKeypad = false },
            onConfirm = { input ->
                val ok = engine.tuneDirectString(input)
                if (ok) {
                    showKeypad = false
                } else {
                    Toast.makeText(context, "Frequência inválida", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    renameSlot?.let { slot ->
        val current = radio.presets.getOrNull(slot)?.name.orEmpty()
        RenamePresetDialog(
            slot = slot,
            initialName = current,
            onDismiss = { renameSlot = null },
            onConfirm = { newName ->
                engine.renamePresetSlot(slot, newName)
                renameSlot = null
            }
        )
    }
}

/** The pulse only exists while scanning: an always-on infinite transition redrew the radio screen at 60 fps. */
@Composable
private fun ScanningBadge() {
    val palette = LocalCentralisPalette.current
    val pulse = rememberInfiniteTransition(label = "scanPulse")
    val pulseAlpha by pulse.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(600), RepeatMode.Reverse),
        label = "scanAlpha"
    )
    // alpha read in the draw phase: no recomposition per frame
    Box(modifier = Modifier.graphicsLayer { alpha = pulseAlpha }) {
        StatusBadge("BUSCANDO...", palette.accentAmber, true)
    }
}

@Composable
private fun StatusBadgesRow(radio: RadioState) {
    val palette = LocalCentralisPalette.current
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (radio.sourceMode == RadioSourceMode.HARDWARE_FM_AM) {
            StatusBadge(if (radio.isStereo) "STEREO" else "MONO", palette.accentEmerald, radio.isStereo)
            StatusBadge(if (radio.isLocMode) "LOC" else "DX", palette.accentCyan, radio.isLocMode)
            if (radio.rdsAfEnabled) StatusBadge("AF", palette.accentCyan, true)
            if (radio.rdsTaEnabled) StatusBadge("TA", palette.accentCyan, true)
            if (radio.isScanning) {
                ScanningBadge()
            }
            Canvas(modifier = Modifier.size(width = 34.dp, height = 16.dp)) {
                val bw = size.width / 7f
                for (i in 0 until 5) {
                    val h = size.height * (0.3f + 0.175f * i)
                    drawRect(
                        color = if (i < radio.signalLevel) palette.accentEmerald else palette.rimHairline,
                        topLeft = Offset(i * bw * 1.4f, size.height - h),
                        size = androidx.compose.ui.geometry.Size(bw, h)
                    )
                }
            }
        } else {
            StatusBadge(if (radio.isBuffering) "CARREGANDO..." else "WEB STREAM", palette.accentCyan, true)
        }
    }
}

@Composable
private fun StatusBadge(label: String, tint: Color, active: Boolean) {
    val palette = LocalCentralisPalette.current
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = if (active) tint else palette.textMuted,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .border(1.dp, (if (active) tint else palette.rimHairline).copy(alpha = 0.6f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

@Composable
private fun SegmentPill(
    label: String,
    active: Boolean,
    enabled: Boolean,
    tint: Color,
    onClick: () -> Unit
) {
    val palette = LocalCentralisPalette.current
    Box(
        modifier = Modifier
            .height(48.dp)
            .width(72.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .then(if (active) Modifier.clip(RoundedCornerShape(14.dp)).background(tint) else automotiveCarbonModifier(RoundedCornerShape(14.dp)))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = if (active) palette.onAccent else palette.textPrimary
        )
    }
}

@Composable
private fun ToolPill(
    label: String,
    icon: ImageVector,
    tint: Color,
    active: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val palette = LocalCentralisPalette.current
    Row(
        modifier = Modifier
            .height(48.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .then(automotiveCarbonModifier(CircleShape, if (active) tint else null))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (active) tint else palette.textPrimary,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PresetBlade(
    modifier: Modifier,
    index: Int,
    freqLabel: String,
    name: String,
    active: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onEdit: () -> Unit
) {
    val palette = LocalCentralisPalette.current
    Box(
        modifier = modifier
            .fillMaxHeight()
            .then(automotiveCarbonModifier(RoundedCornerShape(16.dp), if (active) palette.accentAmber else null))
            .combinedClickable(onClick = onTap, onLongClick = onLongPress)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "P${index + 1}",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (active) palette.accentAmber else palette.textMuted
                )
                Text(
                    text = freqLabel,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (active) palette.accentAmber else palette.textPrimary
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (active) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "Renomear",
                        tint = palette.accentAmber,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onEdit)
                            .padding(8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TunerCircleButton(
    icon: ImageVector,
    tint: Color,
    label: String,
    onClick: () -> Unit
) {
    val palette = LocalCentralisPalette.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(palette.surfaceElevated)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(30.dp))
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
    }
}

@Composable
private fun FrequencyKeypadDialog(
    isAm: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val palette = LocalCentralisPalette.current
    var input by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceElevated,
        title = {
            Text(
                text = if (isAm) "Digite a frequência AM (kHz)" else "Digite a frequência FM (MHz)",
                color = palette.textPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = input.ifBlank { if (isAm) "ex: 810" else "ex: 93.9" },
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Black,
                    color = if (input.isBlank()) palette.textMuted else palette.accentAmber,
                    modifier = Modifier.fillMaxWidth()
                )
                val rows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf(".", "0", "<")
                )
                rows.forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { key ->
                            Box(
                                modifier = Modifier
                                    .size(width = 92.dp, height = 58.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(palette.surfaceCard)
                                    .clickable {
                                        input = when (key) {
                                            "<" -> input.dropLast(1)
                                            "." -> if (input.contains('.') || isAm) input else input + "."
                                            else -> if (input.length < 6) input + key else input
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (key == "<") {
                                    Icon(Icons.Rounded.Backspace, contentDescription = "Apagar", tint = palette.textPrimary)
                                } else {
                                    Text(key, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(input) }) {
                Text("Sintonizar", color = palette.accentAmber, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar", color = palette.textSecondary)
            }
        }
    )
}

@Composable
private fun RenamePresetDialog(
    slot: Int,
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val palette = LocalCentralisPalette.current
    var name by remember { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceElevated,
        title = { Text("Renomear P${slot + 1}", color = palette.textPrimary) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { if (it.length <= 24) name = it },
                singleLine = true,
                label = { Text("Nome da estação") }
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }) {
                Text("Salvar", color = palette.accentAmber, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar", color = palette.textSecondary)
            }
        }
    )
}

@Composable
private fun StationButton(station: DirectoryStation, active: Boolean, onClick: () -> Unit) {
    val palette = LocalCentralisPalette.current
    val catColor = when (station.category) {
        StationCategory.MUSIC -> palette.accentAmber
        StationCategory.NEWS -> palette.accentCyan
        StationCategory.RELIGIOUS -> palette.accentEmerald
        StationCategory.PUBLIC -> palette.textSecondary
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(68.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) palette.accentAmber else palette.surfaceElevated)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            station.name,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = if (active) palette.onAccent else palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (active) palette.onAccent else catColor))
            Spacer(Modifier.width(6.dp))
            Text(
                station.frequencyLabel + if (station.locality.isNotBlank()) " • ${station.locality}" else "",
                style = MaterialTheme.typography.labelMedium,
                color = if (active) palette.onAccent else palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun FilterChipSmall(label: String, active: Boolean, onClick: () -> Unit) {
    val palette = LocalCentralisPalette.current
    Box(
        modifier = Modifier
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) palette.accentAmber else palette.surfaceElevated)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (active) palette.onAccent else palette.textSecondary,
            maxLines = 1
        )
    }
}
