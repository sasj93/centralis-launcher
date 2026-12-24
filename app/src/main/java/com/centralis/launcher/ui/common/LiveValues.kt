package com.centralis.launcher.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

/**
 * Real-time values without heavy recomposition (Topway A133, 2 GB):
 *  - [rememberSmoothedLive]: a needle value that glides to every new sensor sample in ~one sample
 *    period. Read it ONLY inside Canvas/drawBehind (or pass `{ state.value }` lambdas) so each
 *    frame costs a redraw, never a recomposition.
 *  - [rememberLiveInt]: digits that recompose only when the shown integer changes.
 */
@Composable
fun rememberSmoothedLive(source: StateFlow<Float>, glideMs: Int = 110): State<Float> {
    val anim = remember(source) { Animatable(source.value) }
    LaunchedEffect(source) {
        source.collectLatest { target ->
            anim.animateTo(target, tween(durationMillis = glideMs, easing = LinearEasing))
        }
    }
    return anim.asState()
}

@Composable
fun rememberLiveInt(source: StateFlow<Float>, scale: Float = 1f): State<Int> {
    val flow = remember(source, scale) { source.map { (it * scale).roundToInt() }.distinctUntilChanged() }
    return flow.collectAsState(initial = (source.value * scale).roundToInt())
}

@Composable
fun rememberLiveIntFromInt(source: StateFlow<Int>, step: Int = 1): State<Int> {
    val flow = remember(source, step) { source.map { (it / step) * step }.distinctUntilChanged() }
    return flow.collectAsState(initial = (source.value / step) * step)
}
