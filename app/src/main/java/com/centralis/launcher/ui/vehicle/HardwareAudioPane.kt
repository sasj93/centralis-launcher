package com.centralis.launcher.ui.vehicle

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.centralis.launcher.core.audio.AudioBackend
import com.centralis.launcher.core.audio.AudioDspState
import com.centralis.launcher.core.audio.HwBandUi
import com.centralis.launcher.ui.CockpitViewModel
import com.centralis.launcher.ui.theme.LocalCentralisPalette
import kotlin.math.roundToInt

private fun hz(f: Int): String = when {
    f >= 1000 && f % 1000 == 0 -> "${f / 1000} kHz"
    f >= 1000 -> "${f / 1000}.${(f % 1000) / 100} kHz"
    else -> "$f Hz"
}

/** Hardware (MCU) audio processor controls: EQ, loudness, fader/balance, sub, master volume, SCV. */
@Composable
fun HardwareAudioPane(viewModel: CockpitViewModel) {
    val palette = LocalCentralisPalette.current
    val engine = viewModel.audioDspEngine
    val dsp by engine.state.collectAsState()

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(shape = RoundedCornerShape(16.dp), color = palette.surfaceElevated, border = BorderStroke(1.dp, palette.rimHairline)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.width(210.dp)) {
                    Text(
                        when (dsp.backend) {
                            AudioBackend.HARDWARE -> "Processador da central"
                            AudioBackend.SOFTWARE -> "Equalizador por software"
                            AudioBackend.DETECTING -> "Detectando áudio…"
                            AudioBackend.NONE -> "Áudio sem processador"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )
                    Text(dsp.status, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary, maxLines = 2)
                }
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val enabled = dsp.backend == AudioBackend.HARDWARE || dsp.backend == AudioBackend.SOFTWARE
                    dsp.presets.forEach { preset ->
                        val active = dsp.selectedPresetId == preset.id
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) palette.accentEmerald.copy(alpha = 0.2f) else palette.surfaceCard)
                                .border(1.dp, if (active) palette.accentEmerald else palette.rimHairline, RoundedCornerShape(10.dp))
                                .clickable(enabled = enabled) { engine.applyPreset(preset) }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(
                                preset.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = when {
                                    !enabled -> palette.textMuted
                                    active -> palette.accentEmerald
                                    else -> palette.textPrimary
                                }
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Volume sensível à velocidade", style = MaterialTheme.typography.labelMedium, color = palette.textPrimary)
                        Text(
                            when {
                                !dsp.scvEnabled -> "Desativado"
                                dsp.inCall -> "Pausado (ligação)"
                                else -> "+${dsp.scvActiveBoostSteps} de no máx. +4"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                    }
                    Switch(checked = dsp.scvEnabled, onCheckedChange = { viewModel.setScvEnabled(it) })
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(
                modifier = Modifier.weight(1.45f).fillMaxHeight(),
                shape = RoundedCornerShape(16.dp),
                color = palette.surfaceElevated,
                border = BorderStroke(1.dp, palette.rimHairline)
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    when (dsp.backend) {
                        AudioBackend.SOFTWARE -> SoftwareEq(dsp, onBand = engine::setSoftwareBandLevel)
                        else -> HardwareEq(
                            dsp,
                            onBand = engine::setBandDb,
                            onFreq = engine::setBandFrequencyIndex,
                            onLoudness = engine::setLoudness
                        )
                    }
                }
            }

            Surface(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                shape = RoundedCornerShape(16.dp),
                color = palette.surfaceElevated,
                border = BorderStroke(1.dp, palette.rimHairline)
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val vol = dsp.hwVolume
                    if (vol != null) {
                        LabeledSlider(
                            title = "Volume (central)", value = vol, min = 0, max = dsp.hwVolumeMax,
                            valueText = if (dsp.hwMuted) "mudo" else "$vol/${dsp.hwVolumeMax}",
                            color = palette.accentCyan, onChange = engine::setHardwareVolume
                        )
                    }
                    val fr = dsp.faderRange
                    val fv = dsp.fader
                    if (fr != null && fv != null) {
                        LabeledSlider(
                            title = "Fader  (frente ⟷ trás)", value = fv, min = fr.min, max = fr.max,
                            valueText = zoneText(fv, fr.default, "F", "T"), color = palette.accentEmerald, onChange = engine::setFader
                        )
                    }
                    val br = dsp.balanceRange
                    val bv = dsp.balance
                    if (br != null && bv != null) {
                        LabeledSlider(
                            title = "Balanço  (esq ⟷ dir)", value = bv, min = br.min, max = br.max,
                            valueText = zoneText(bv, br.default, "E", "D"), color = palette.accentEmerald, onChange = engine::setBalance
                        )
                    }
                    if (fr != null || br != null) {
                        Chip("Centralizar", active = false, enabled = true) { engine.centerFaderBalance() }
                    }
                    val sr = dsp.subwooferRange
                    val sv = dsp.subwoofer
                    if (sr != null && sv != null) {
                        LabeledSlider(
                            title = "Subwoofer", value = sv, min = sr.min, max = sr.max,
                            valueText = "${sv - sr.default}", color = palette.accentAmber, onChange = engine::setSubwoofer
                        )
                    }
                    if (dsp.backend != AudioBackend.HARDWARE) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Fallback por software", style = MaterialTheme.typography.labelMedium, color = palette.textPrimary)
                                Text(
                                    "Só sem MCU (emulador). Digital, pode distorcer, não afeta o rádio.",
                                    style = MaterialTheme.typography.labelSmall, color = palette.textSecondary
                                )
                            }
                            Switch(checked = dsp.softwareFallbackEnabled, onCheckedChange = engine::setSoftwareFallbackEnabled)
                        }
                    }
                    dsp.mcuVersion?.let {
                        Text("MCU $it · chip ${dsp.chipCode ?: "?"}", style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
                    }
                    Chip("Reler da central", active = false, enabled = dsp.backend == AudioBackend.HARDWARE) { engine.refreshHardware() }
                }
            }
        }
    }
}

private fun zoneText(v: Int, center: Int, low: String, high: String): String = when {
    v == center -> "centro"
    v < center -> "$low ${center - v}"
    else -> "$high ${v - center}"
}

@Composable
private fun HardwareEq(
    dsp: AudioDspState,
    onBand: (Int, Int) -> Unit,
    onFreq: (Int, Int) -> Unit,
    onLoudness: (Int) -> Unit
) {
    val palette = LocalCentralisPalette.current
    Text("Equalizador (vale para FM/AM, Bluetooth e mídia)", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
    if (dsp.bands.isEmpty()) {
        Text(
            when (dsp.backend) {
                AudioBackend.HARDWARE -> "Este chip (${dsp.chip.label}) não tem EQ controlável pelo Centralis. Use o app EQ de fábrica."
                AudioBackend.DETECTING -> "Aguardando o MCU responder…"
                else -> "Sem processador de hardware. Ative o fallback por software se estiver no emulador."
            },
            style = MaterialTheme.typography.bodySmall, color = palette.textSecondary
        )
    }
    val rows = dsp.bands.chunked(2)
    rows.forEach { pair ->
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            pair.forEach { band -> BandControl(band, Modifier.weight(1f), onBand, onFreq) }
            if (pair.size == 1) Box(Modifier.weight(1f))
        }
    }
    if (dsp.loudnessLevels.size > 1) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Loudness", style = MaterialTheme.typography.labelMedium, color = palette.accentAmber, modifier = Modifier.width(76.dp))
            dsp.loudnessLevels.forEachIndexed { i, lv ->
                val label = when {
                    i == 0 -> "Desl."
                    dsp.loudnessLevels.size == 2 -> "Lig."
                    else -> "Nível $i"
                }
                Chip(label, active = dsp.loudness == lv, enabled = true) { onLoudness(lv) }
            }
        }
    }
}

@Composable
private fun BandControl(band: HwBandUi, modifier: Modifier, onBand: (Int, Int) -> Unit, onFreq: (Int, Int) -> Unit) {
    val palette = LocalCentralisPalette.current
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(hz(band.freqHz), style = MaterialTheme.typography.labelMedium, color = palette.textSecondary, modifier = Modifier.width(62.dp))
            Slider(
                value = band.db.toFloat(),
                onValueChange = { onBand(band.sub, it.roundToInt()) },
                valueRange = band.minDb.toFloat()..band.maxDb.toFloat(),
                steps = (band.maxDb - band.minDb - 1).coerceAtLeast(0),
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(thumbColor = palette.accentCyan, activeTrackColor = palette.accentCyan)
            )
            Text(if (band.db > 0) "+${band.db}" else "${band.db}", style = MaterialTheme.typography.labelMedium, color = palette.textPrimary, modifier = Modifier.width(30.dp))
        }
        if (band.freqOptionsHz.size > 1) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(start = 62.dp)) {
                band.freqOptionsHz.forEachIndexed { i, f ->
                    Chip(hz(f), active = band.freqIndex == i, enabled = true, compact = true) { onFreq(band.sub, i) }
                }
            }
        }
    }
}

@Composable
private fun SoftwareEq(dsp: AudioDspState, onBand: (Int, Int) -> Unit) {
    val palette = LocalCentralisPalette.current
    Text("Equalizador por software (sessão global)", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
    dsp.softwareBands.forEach { band ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(hz(band.centerFreqHz), style = MaterialTheme.typography.labelMedium, color = palette.textSecondary, modifier = Modifier.width(62.dp))
            Slider(
                value = band.levelMb.toFloat(),
                onValueChange = { onBand(band.index, it.roundToInt()) },
                valueRange = dsp.softwareMinMb.toFloat()..dsp.softwareMaxMb.toFloat(),
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(thumbColor = palette.accentAmber, activeTrackColor = palette.accentAmber)
            )
            Text("${band.levelMb / 100} dB", style = MaterialTheme.typography.labelMedium, color = palette.textPrimary, modifier = Modifier.width(48.dp))
        }
    }
}

@Composable
private fun LabeledSlider(title: String, value: Int, min: Int, max: Int, valueText: String, color: Color, onChange: (Int) -> Unit) {
    val palette = LocalCentralisPalette.current
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = palette.textPrimary)
            Text(valueText, style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt()) },
            valueRange = min.toFloat()..max.toFloat().coerceAtLeast(min + 1f),
            steps = (max - min - 1).coerceAtLeast(0),
            colors = SliderDefaults.colors(thumbColor = color, activeTrackColor = color)
        )
    }
}

@Composable
private fun Chip(label: String, active: Boolean, enabled: Boolean, compact: Boolean = false, onClick: () -> Unit) {
    val palette = LocalCentralisPalette.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) palette.accentCyan.copy(alpha = 0.18f) else palette.surfaceCard)
            .border(1.dp, if (active) palette.accentCyan else palette.rimHairline, RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = if (compact) 6.dp else 10.dp, vertical = if (compact) 3.dp else 6.dp)
    ) {
        Text(
            label,
            style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
            color = when {
                !enabled -> palette.textMuted
                active -> palette.accentCyan
                else -> palette.textPrimary
            }
        )
    }
}
