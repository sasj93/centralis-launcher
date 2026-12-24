package com.centralis.launcher.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class CentralisPalette(
    val isDark: Boolean,
    val ground: Color,
    val surfaceRail: Color,
    val surfaceCard: Color,
    val surfaceElevated: Color,
    val rimHairline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accentCyan: Color,
    val accentEmerald: Color,
    val accentAmber: Color,
    val accentCrimson: Color
)

/**
 * Night: neutral graphite (no blue cast), low-glare surfaces separated by tone instead of borders.
 * Text and accents are tuned for >= 4.5:1 on every surface level.
 */
val ObsidianNightPalette = CentralisPalette(
    isDark = true,
    ground = Color(0xFF07090C),
    surfaceRail = Color(0xFF0B0D12),
    surfaceCard = Color(0xFF12161C),
    surfaceElevated = Color(0xFF1A1F27),
    rimHairline = Color(0xFF272E39),
    textPrimary = Color(0xFFF3F5F8),
    textSecondary = Color(0xFFA9B3C1),
    textMuted = Color(0xFF7D8898),
    accentCyan = Color(0xFF4CC2FF),
    accentEmerald = Color(0xFF30D07A),
    accentAmber = Color(0xFFFFB02E),
    accentCrimson = Color(0xFFFF5A5F)
)

/**
 * Day (strong sun): white cards on a cool-grey ground, near-black text, accents darkened so
 * coloured text keeps >= 4.5:1 on white.
 */
val TitaniumDayPalette = CentralisPalette(
    isDark = false,
    ground = Color(0xFFEEF1F5),
    surfaceRail = Color(0xFFE4E8EE),
    surfaceCard = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFF5F7FA),
    rimHairline = Color(0xFFCFD6E0),
    textPrimary = Color(0xFF0B1220),
    textSecondary = Color(0xFF3F4B5C),
    textMuted = Color(0xFF5B6778),
    accentCyan = Color(0xFF0A6ED1),
    accentEmerald = Color(0xFF0E7A3A),
    accentAmber = Color(0xFFB45309),
    accentCrimson = Color(0xFFD32F2F)
)

val LocalCentralisPalette = staticCompositionLocalOf { ObsidianNightPalette }

/**
 * Car scale: the head unit is 1280x720 at 160 dpi (1 sp = 1 px, ~0.16 mm), read at arm's length.
 * Nothing in the scale is below 12.5 sp and every Material slot is defined (the M3 defaults for
 * titleSmall/bodySmall/labelLarge were smaller than our own labels).
 */
private val CentralisTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 56.sp,
        lineHeight = 60.sp,
        letterSpacing = -0.5.sp,
        fontFeatureSettings = "tnum"
    ),
    displayMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 44.sp,
        lineHeight = 48.sp,
        letterSpacing = -0.5.sp,
        fontFeatureSettings = "tnum"
    ),
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 36.sp,
        lineHeight = 40.sp,
        fontFeatureSettings = "tnum"
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 32.sp,
        lineHeight = 38.sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp,
        lineHeight = 32.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 21.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 17.sp,
        lineHeight = 22.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 17.sp,
        lineHeight = 23.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 18.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.5.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.2.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.5.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp
    )
)

private val CentralisShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun CentralisTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit
) {
    val palette = if (darkTheme) ObsidianNightPalette else TitaniumDayPalette
    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = palette.accentCyan,
            onPrimary = Color(0xFF03121E),
            secondary = palette.accentEmerald,
            onSecondary = Color(0xFF04150A),
            background = palette.ground,
            onBackground = palette.textPrimary,
            surface = palette.surfaceCard,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceElevated,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.rimHairline,
            error = palette.accentCrimson
        )
    } else {
        lightColorScheme(
            primary = palette.accentCyan,
            onPrimary = Color.White,
            secondary = palette.accentEmerald,
            onSecondary = Color.White,
            background = palette.ground,
            onBackground = palette.textPrimary,
            surface = palette.surfaceCard,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceElevated,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.rimHairline,
            error = palette.accentCrimson
        )
    }

    CompositionLocalProvider(LocalCentralisPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = CentralisTypography,
            shapes = CentralisShapes,
            content = content
        )
    }
}
