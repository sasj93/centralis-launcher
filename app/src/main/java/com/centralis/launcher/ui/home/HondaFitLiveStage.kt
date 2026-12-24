package com.centralis.launcher.ui.home

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.min
import kotlin.math.sin

/**
 * Pre-rendered stage bitmaps (tools/fit3d): one full-resolution base frame, an atlas holding only the
 * wheel pixels that change in rotation frames 1..N-1 (stacked vertically, [wheelH] px each) and, at
 * night, the headlight/tail-light pool that is drawn on the road behind the car.
 */
private class FitStageAssets(
    val base: ImageBitmap,
    val wheels: ImageBitmap?,
    val glow: ImageBitmap?,
    val frames: Int,
    val wheelX: Int,
    val wheelY: Int,
    val wheelW: Int,
    val wheelH: Int
)

private fun loadFitStage(context: Context, isNight: Boolean): FitStageAssets? {
    fun bitmap(name: String): ImageBitmap? = runCatching {
        context.assets.open("vehicle/$name").use { BitmapFactory.decodeStream(it) }?.asImageBitmap()
    }.getOrNull()

    val mode = if (isNight) "night" else "day"
    val base = bitmap("fit_$mode.webp") ?: return null
    val wheels = bitmap("fit_${mode}_wheels.webp")
    val spec = runCatching {
        JSONObject(context.assets.open("vehicle/fit_stage.json").bufferedReader().use { it.readText() })
    }.getOrNull()
    val rect = spec?.optJSONObject("wheels")
    val hasWheels = wheels != null && rect != null && rect.optInt("h") > 0
    return FitStageAssets(
        base = base,
        wheels = if (hasWheels) wheels else null,
        glow = if (isNight) bitmap("fit_night_glow.webp") else null,
        frames = if (hasWheels) spec?.optInt("frames", 1) ?: 1 else 1,
        wheelX = rect?.optInt("x") ?: 0,
        wheelY = rect?.optInt("y") ?: 0,
        wheelW = rect?.optInt("w") ?: 0,
        wheelH = rect?.optInt("h") ?: 0
    )
}

/**
 * Lightweight Tesla/BYD-style live straight-rear 3D Silver 2013 Honda Fit GE8 cockpit stage.
 * Rendered in Blender from the Jazz MK2 facelift model at 960x540 (2.5x the previous frames). Low RAM
 * by design: one base frame per theme (~2 MB decoded) plus a small atlas with just the wheel pixels of
 * the rotation frames, paused cleanly when idle (`0 km/h`), over symmetrical perspective lane markings.
 * Day = lights OFF; Night = tail lights ON and a contained headlight pool on the road ahead.
 */
@Composable
fun HondaFitLiveStage(
    speedKmh: Float,
    isNight: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    var assets by remember { mutableStateOf<FitStageAssets?>(null) }
    var frameIndex by remember { mutableIntStateOf(0) }
    var roadPhase by remember { mutableFloatStateOf(0f) }
    var beamShimmer by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(isNight) {
        assets = withContext(Dispatchers.IO) { loadFitStage(context, isNight) }
    }

    val frameCount = assets?.frames ?: 0
    // The loop below lives across speed changes: read the latest speed, not the one captured at launch.
    val speedNow by androidx.compose.runtime.rememberUpdatedState(speedKmh)
    LaunchedEffect(speedKmh >= 1.5f, frameCount) {
        if (frameCount == 0) return@LaunchedEffect
        if (speedKmh < 1.5f) {
            frameIndex = 0
            beamShimmer = 0f
            return@LaunchedEffect
        }
        var lastNs = 0L
        var lastPublishNs = 0L
        var accumPhase = frameIndex.toFloat()
        var phase = roadPhase
        var clock = 0f
        while (true) {
            withFrameNanos { now ->
                if (lastNs != 0L) {
                    val dt = ((now - lastNs) / 1_000_000_000f).coerceIn(0f, 0.08f)
                    val fps = (5f + (speedNow / 100f) * 19f).coerceIn(5f, 24f)
                    accumPhase = (accumPhase + dt * fps) % frameCount
                    phase = (phase + dt * (fps / 8f)) % 1f
                    clock += dt
                    // The animation has at most 24 frames/s: publish state (= redraw the stage) at
                    // ~25 Hz instead of every 60 Hz vsync, which more than halves the A133's work.
                    if (now - lastPublishNs >= 40_000_000L) {
                        lastPublishNs = now
                        frameIndex = accumPhase.toInt().coerceIn(0, frameCount - 1)
                        roadPhase = phase
                        // Subtle headlight shimmer from road vibration, a little stronger with speed
                        val amount = (speedNow / 80f).coerceIn(0.3f, 1f)
                        beamShimmer = amount * (0.6f * sin(clock * 9.1f) + 0.4f * sin(clock * 23.7f))
                    }
                }
                lastNs = now
            }
        }
    }

    Canvas(
        modifier = modifier.semantics { contentDescription = "Honda Fit 2013 Prata" }
    ) {
        // Straight symmetrical Tesla/BYD perspective road rails aligned with straight-rear Fit
        val vanishX = size.width * 0.50f
        val vanishY = size.height * 0.36f
        val bottomY = size.height * 0.96f
        val laneAlpha = if (isNight) 0.22f else 0.18f

        drawLine(
            color = accentColor.copy(alpha = laneAlpha),
            start = Offset(size.width * 0.34f, vanishY),
            end = Offset(size.width * 0.08f, bottomY),
            strokeWidth = 2f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = accentColor.copy(alpha = laneAlpha),
            start = Offset(size.width * 0.66f, vanishY),
            end = Offset(size.width * 0.92f, bottomY),
            strokeWidth = 2f,
            cap = StrokeCap.Round
        )

        // Straight scrolling center lane dashes
        val dashes = 4
        for (d in 0 until dashes) {
            val t0 = ((d.toFloat() - roadPhase + dashes) % dashes) / dashes.toFloat()
            val t1 = (t0 + 0.14f).coerceAtMost(1f)
            if (t1 <= t0) continue
            val y0 = vanishY + (bottomY - vanishY) * t0
            val y1 = vanishY + (bottomY - vanishY) * t1
            drawLine(
                color = accentColor.copy(alpha = laneAlpha * (0.35f + 0.65f * t0)),
                start = Offset(vanishX, y0),
                end = Offset(vanishX, y1),
                strokeWidth = 1.5f + 2.5f * t0,
                cap = StrokeCap.Round
            )
        }

        // Car frame fitted and centred in the stage (same placement as ContentScale.Fit)
        val current = assets ?: return@Canvas
        val scale = min(size.width / current.base.width, size.height / current.base.height)
        val left = (size.width - current.base.width * scale) / 2f
        val top = (size.height - current.base.height * scale) / 2f
        withTransform({
            translate(left, top)
            scale(scale, scale, pivot = Offset.Zero)
        }) {
            val frameSize = IntSize(current.base.width, current.base.height)

            // Night: low-beam pools on the asphalt ahead + faint red tail-light spill, behind the car
            val glow = current.glow
            if (isNight && glow != null) {
                drawImage(
                    image = glow,
                    dstSize = frameSize,
                    alpha = (0.93f + 0.07f * beamShimmer).coerceIn(0f, 1f),
                    filterQuality = FilterQuality.Low
                )
            }

            drawImage(image = current.base, dstSize = frameSize, filterQuality = FilterQuality.Medium)

            // Wheel rotation: overlay only the wheel pixels of the current frame
            val wheels = current.wheels
            if (wheels != null && frameIndex > 0 && frameIndex * current.wheelH <= wheels.height) {
                drawImage(
                    image = wheels,
                    srcOffset = IntOffset(0, (frameIndex - 1) * current.wheelH),
                    srcSize = IntSize(current.wheelW, current.wheelH),
                    dstOffset = IntOffset(current.wheelX, current.wheelY),
                    dstSize = IntSize(current.wheelW, current.wheelH),
                    filterQuality = FilterQuality.Medium
                )
            }
        }
    }
}

/**
 * Loads the pre-rendered transparent 3D Silver Honda Fit top-rear vehicle marker bitmap for
 * MapLibre Style icon registration (`car-icon`).
 */
internal fun loadFitMapMarkerBitmap(context: Context, isDark: Boolean): Bitmap? {
    val fileName = if (isDark) "vehicle/fit_map_night.webp" else "vehicle/fit_map_day.webp"
    val raw = runCatching {
        context.assets.open(fileName).use { BitmapFactory.decodeStream(it) }
    }.getOrNull() ?: return null

    val scaled = Bitmap.createScaledBitmap(raw, 108, 144, true)
    if (scaled != raw) raw.recycle()
    return scaled
}
