package com.centralis.launcher.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.LocalPolice
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Traffic
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Flat tonal panel: one opaque fill and at most one hairline. No gradients, no shadow, no blur, so
 * a panel costs a single rounded-rect draw on the PowerVR GE8300. In the dark theme the tone step
 * alone separates the panel from the ground; the light theme keeps a hairline because white on
 * light grey washes out under direct sun. [accentGlow] marks the panel as "live" with a coloured rim.
 */
@Composable
fun automotiveCarbonModifier(
    shape: Shape = RoundedCornerShape(22.dp),
    accentGlow: Color? = null
): Modifier {
    val palette = LocalCentralisPalette.current
    val base = Modifier.clip(shape).background(palette.surfaceCard)
    return when {
        accentGlow != null -> base.border(1.5.dp, accentGlow.copy(alpha = if (palette.isDark) 0.55f else 0.8f), shape)
        palette.isDark -> base
        else -> base.border(1.dp, palette.rimHairline, shape)
    }
}

/** Text/icon colour that stays readable on top of a filled accent (dark ink at night, white by day). */
val CentralisPalette.onAccent: Color
    get() = if (isDark) Color(0xFF05111A) else Color.White

/**
 * One segmented control for the whole launcher (sub-tabs, bands, filters): a tonal track with a
 * filled selection. 48 dp tall by default so it can be hit while driving.
 */
@Composable
fun CentralisSegmented(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = LocalCentralisPalette.current.accentCyan,
    height: Dp = 48.dp,
    enabled: (Int) -> Boolean = { true }
) {
    val palette = LocalCentralisPalette.current
    Row(
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(14.dp))
            .background(if (palette.isDark) palette.surfaceCard else palette.surfaceRail)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        labels.forEachIndexed { idx, label ->
            val active = idx == selectedIndex
            val on = enabled(idx)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (active) accent else Color.Transparent)
                    .clickable(enabled = on) { onSelect(idx) }
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    color = when {
                        active -> palette.onAccent
                        on -> palette.textSecondary
                        else -> palette.textMuted.copy(alpha = 0.5f)
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Authentic Brazilian CTB R-19 Speed Limit Sign (white circular plate, thick crimson border, bold black numeral).
 */
@Composable
fun BrazilianSpeedLimitSign(
    limitKmh: Int,
    sizeDp: Dp = 54.dp,
    isOverspeeding: Boolean = false
) {
    val ringSize = (sizeDp.value * 0.115f).dp
    Box(
        modifier = Modifier
            .size(sizeDp)
            .clip(CircleShape)
            .background(Color.White)
            .border(ringSize, if (isOverspeeding) Color(0xFFEF4444) else Color(0xFFDC2626), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "$limitKmh",
            color = Color(0xFF0A0D14),
            fontWeight = FontWeight.ExtraBold,
            fontSize = (sizeDp.value * 0.38f).sp,
            letterSpacing = (-0.5).sp
        )
    }
}

/**
 * Global Waze-grade floating Speed Camera / Radar Alert Banner.
 * Appears smoothly over ANY screen (Map, Home, Music, Radio) when approaching a radar.
 */
