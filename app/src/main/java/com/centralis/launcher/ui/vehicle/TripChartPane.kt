package com.centralis.launcher.ui.vehicle

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.centralis.launcher.core.obd.TripSample
import com.centralis.launcher.core.obd.TripSeries
import com.centralis.launcher.ui.CockpitViewModel
import com.centralis.launcher.ui.theme.LocalCentralisPalette
import java.util.Locale

/** Trip history charts: up to 3 series stacked on the same time axis. */
@Composable
fun TripChartPane(viewModel: CockpitViewModel) {
    val p = LocalCentralisPalette.current
    val samples by viewModel.tripRecorder.samples.collectAsState()
    var selected by remember { mutableStateOf(listOf(TripSeries.SPEED, TripSeries.RPM, TripSeries.COOLANT)) }
    var windowMin by remember { mutableStateOf(15) }
    val colors = listOf(p.accentCyan, p.accentAmber, p.accentEmerald)

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TripSeries.entries.forEach { s ->
                val on = s in selected
                Chip(s.label, on) {
                    selected = when {
                        on && selected.size > 1 -> selected - s
                        !on && selected.size < 3 -> selected + s
                        !on -> selected.drop(1) + s
                        else -> selected
                    }
                }
            }
            Box(Modifier.weight(1f))
            listOf(5, 15, 30, 60, 120).forEach { m -> Chip(if (m < 60) "$m min" else "${m / 60} h", windowMin == m) { windowMin = m } }
        }
        val visible = samples.takeLast(windowMin * 60)
        if (visible.size < 5) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Os gráficos começam a aparecer com o scanner conectado e o motor ligado.", color = p.textSecondary)
            }
            return@Column
        }
        selected.forEachIndexed { i, series ->
            SeriesChart(series, visible, colors[i % colors.size], Modifier.weight(1f).fillMaxWidth())
        }
        Text(
            "Últimos ${visible.size / 60} min ${visible.size % 60} s desta viagem",
            style = MaterialTheme.typography.labelSmall, color = p.textMuted
        )
    }
}

@Composable
private fun SeriesChart(series: TripSeries, data: List<TripSample>, color: Color, modifier: Modifier) {
    val p = LocalCentralisPalette.current
    val values = data.map(series.pick)
    val min = values.minOrNull() ?: 0f
    val max = values.maxOrNull() ?: 1f
    val span = (max - min).takeIf { it > 0.001f } ?: 1f
    val last = values.lastOrNull() ?: 0f
    fun f(v: Float) = if (series == TripSeries.RPM) v.toInt().toString() else String.format(Locale.US, "%.1f", v)

    Surface(modifier = modifier, shape = RoundedCornerShape(14.dp), color = p.surfaceElevated, border = BorderStroke(1.dp, p.rimHairline)) {
        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${series.label}: ${f(last)} ${series.unit}", fontWeight = FontWeight.Bold, color = color, style = MaterialTheme.typography.labelLarge)
                Text("mín ${f(min)} • máx ${f(max)}", color = p.textSecondary, style = MaterialTheme.typography.labelSmall)
            }
            Canvas(Modifier.fillMaxSize().padding(top = 4.dp)) {
                val w = size.width
                val h = size.height
                // light grid
                for (g in 1..3) {
                    val y = h * g / 4f
                    drawLine(p.rimHairline, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
                }
                // one point per horizontal pixel bucket (average), so 7200 samples stay cheap
                val buckets = minOf(values.size, w.toInt().coerceAtLeast(2))
                val path = Path()
                for (b in 0 until buckets) {
                    val from = b * values.size / buckets
                    val to = ((b + 1) * values.size / buckets).coerceAtLeast(from + 1)
                    val avg = values.subList(from, to).average().toFloat()
                    val x = w * b / (buckets - 1).coerceAtLeast(1)
                    val y = h - (avg - min) / span * h
                    if (b == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, color, style = Stroke(width = 3f))
            }
        }
    }
}

@Composable
private fun Chip(label: String, on: Boolean, onClick: () -> Unit) {
    val p = LocalCentralisPalette.current
    Box(
        Modifier.clip(RoundedCornerShape(10.dp))
            .background(if (on) p.accentCyan.copy(alpha = 0.18f) else p.surfaceElevated)
            .border(1.dp, if (on) p.accentCyan else p.rimHairline, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) { Text(label, style = MaterialTheme.typography.labelMedium, color = if (on) p.accentCyan else p.textPrimary) }
}
