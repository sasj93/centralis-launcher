package com.centralis.launcher.ui.phone

import com.centralis.launcher.ui.theme.automotiveCarbonModifier
import com.centralis.launcher.ui.theme.onAccent
import android.os.SystemClock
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.centralis.launcher.core.bt.BtCallState
import com.centralis.launcher.core.bt.BtPhoneState
import com.centralis.launcher.core.bt.TopwayBtBridge
import com.centralis.launcher.ui.CockpitViewModel
import com.centralis.launcher.ui.theme.CentralisPalette
import com.centralis.launcher.ui.theme.LocalCentralisPalette
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun PhoneScreen(viewModel: CockpitViewModel) {
    val palette = LocalCentralisPalette.current
    val bt by viewModel.btBridge.state.collectAsState()
    var number by rememberSaveable { mutableStateOf("") }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(
            modifier = Modifier
                .weight(0.44f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            PhoneStatusCard(bt, palette)
            BtMusicCard(bt, palette, viewModel.btBridge, Modifier.weight(1f))
        }
        Column(
            modifier = Modifier
                .weight(0.56f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            DialerCard(
                number = number,
                onNumberChange = { number = it },
                enabled = bt.connected,
                palette = palette,
                onCall = {
                    viewModel.btBridge.dial(number)
                    number = ""
                },
                modifier = Modifier.weight(1f)
            )
            RecentsRow(bt, palette) { viewModel.btBridge.dial(it) }
        }
    }
}

@Composable
private fun PhoneStatusCard(bt: BtPhoneState, palette: CentralisPalette) {
    Card(palette) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background((if (bt.connected) palette.accentCyan else palette.textMuted).copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (bt.connected) Icons.Rounded.PhoneAndroid else Icons.Rounded.BluetoothDisabled,
                    contentDescription = null,
                    tint = if (bt.connected) palette.accentCyan else palette.textMuted,
                    modifier = Modifier.size(28.dp)
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = when {
                        !bt.serviceAvailable -> "Bluetooth da central indisponível"
                        bt.connected -> bt.phoneName.ifBlank { "Celular conectado" }
                        else -> "Nenhum celular conectado"
                    },
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (bt.connected) "Conectado via Bluetooth"
                    else "Pareie com \"${bt.headUnitBtName.ifBlank { "ADAK BT" }}\" • PIN ${bt.headUnitBtPin.ifBlank { "0000" }}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
            }
        }
        if (bt.connected) {
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                BarsIndicator("Sinal", bt.signalBars, palette.accentEmerald, palette)
                BarsIndicator("Bateria", bt.batteryBars, if (bt.batteryBars in 0..1) palette.accentCrimson else palette.accentCyan, palette)
            }
        }
    }
}

@Composable
private fun BarsIndicator(label: String, bars: Int, color: Color, palette: CentralisPalette) {
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Text("$label ", style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
        if (bars < 0) {
            Text("--", style = MaterialTheme.typography.labelMedium, color = palette.textMuted)
        } else {
            repeat(5) { i ->
                Box(
                    Modifier
                        .width(6.dp)
                        .height((6 + i * 3).dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (i < bars) color else palette.rimHairline)
                )
            }
        }
    }
}

@Composable
private fun BtMusicCard(bt: BtPhoneState, palette: CentralisPalette, bridge: TopwayBtBridge, modifier: Modifier) {
    Card(palette, modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Bluetooth, null, tint = palette.accentCyan, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("MÚSICA DO CELULAR", style = MaterialTheme.typography.labelLarge, color = palette.accentCyan, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = bt.trackTitle.ifBlank { if (bt.connected) "Toque play para ouvir pelo carro" else "Conecte um celular" },
            style = MaterialTheme.typography.headlineSmall,
            color = palette.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (bt.trackArtist.isNotBlank()) {
            Text(bt.trackArtist, style = MaterialTheme.typography.bodyLarge, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.weight(1f))
        if (bt.trackDurationMs > 0) {
            LinearProgressIndicator(drawStopIndicator = {}, gapSize = 0.dp, 
                progress = { (bt.trackPositionMs.toFloat() / bt.trackDurationMs).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                color = palette.accentCyan,
                trackColor = palette.rimHairline
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatClock(bt.trackPositionMs), style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
                Text(formatClock(bt.trackDurationMs), style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
            }
            Spacer(Modifier.height(8.dp))
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            RoundAction(Icons.Rounded.SkipPrevious, "Anterior", palette.surfaceElevated, palette.textPrimary, 68, bt.connected) { bridge.musicPrevious() }
            RoundAction(Icons.Rounded.PlayArrow, "Play/Pause", palette.accentCyan, palette.onAccent, 84, bt.connected) {
                bridge.openBtMusicSource()
                bridge.musicPlayPause()
            }
            RoundAction(Icons.Rounded.SkipNext, "Próxima", palette.surfaceElevated, palette.textPrimary, 68, bt.connected) { bridge.musicNext() }
        }
    }
}

@Composable
private fun DialerCard(
    number: String,
    onNumberChange: (String) -> Unit,
    enabled: Boolean,
    palette: CentralisPalette,
    onCall: () -> Unit,
    modifier: Modifier
) {
    Card(palette, modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = number.ifBlank { "Digite o número" },
                style = MaterialTheme.typography.displaySmall.copy(letterSpacing = 1.sp),
                color = if (number.isBlank()) palette.textMuted else palette.textPrimary,
                modifier = Modifier.weight(1f),
                maxLines = 1
            )
            if (number.isNotEmpty()) {
                Icon(
                    Icons.AutoMirrored.Rounded.Backspace,
                    contentDescription = "Apagar",
                    tint = palette.textSecondary,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable { onNumberChange(number.dropLast(1)) }
                        .padding(10.dp)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        val keys = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("*", "0", "#")
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            keys.forEach { row ->
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { key ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.surfaceElevated)
                                .clickable { if (number.length < 20) onNumberChange(number + key) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(key, style = MaterialTheme.typography.headlineLarge, color = palette.textPrimary, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        val canCall = enabled && number.isNotBlank()
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(if (canCall) palette.accentEmerald else palette.surfaceElevated)
                .clickable(enabled = canCall, onClick = onCall),
            contentAlignment = Alignment.Center
        ) {
            val ink = if (canCall) palette.onAccent else palette.textMuted
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Call, null, tint = ink, modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(10.dp))
                Text(if (enabled) "Ligar" else "Conecte o celular para ligar", color = ink, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun RecentsRow(bt: BtPhoneState, palette: CentralisPalette, onDial: (String) -> Unit) {
    if (bt.recentCalls.isEmpty()) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        bt.recentCalls.take(4).forEach { call ->
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
                    .then(automotiveCarbonModifier(RoundedCornerShape(16.dp)))
                    .clickable(enabled = bt.connected) { onDial(call.number) }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    if (call.incoming) Icons.AutoMirrored.Rounded.CallReceived else Icons.AutoMirrored.Rounded.CallMade,
                    null,
                    tint = palette.accentEmerald,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    call.label.ifBlank { call.number },
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** Full-stage call card shown over any tab while a call is ringing, dialing or active. */
@Composable
fun BtCallOverlay(bt: BtPhoneState, bridge: TopwayBtBridge) {
    val palette = LocalCentralisPalette.current
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(bt.callState) {
        while (bt.callState == BtCallState.ACTIVE) {
            now = SystemClock.elapsedRealtime()
            delay(1000)
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.62f))
            .clickable(enabled = false) {},
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(560.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(palette.surfaceCard)
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val statusText = when (bt.callState) {
                BtCallState.INCOMING -> "Chamada recebida"
                BtCallState.OUTGOING -> "Chamando…"
                BtCallState.ACTIVE -> formatClock(if (bt.callActiveSinceMs > 0) now - bt.callActiveSinceMs else 0L)
                BtCallState.IDLE -> ""
            }
            Text(statusText.uppercase(Locale.ROOT), style = MaterialTheme.typography.labelLarge, color = palette.accentEmerald, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Text(bt.callerLabel, style = MaterialTheme.typography.headlineLarge, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (bt.callName.isNotBlank() && bt.callNumber.isNotBlank()) {
                Text(bt.callNumber, style = MaterialTheme.typography.titleMedium, color = palette.textSecondary)
            }
            Spacer(Modifier.height(26.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                if (bt.callState == BtCallState.INCOMING) {
                    LabeledAction(Icons.Rounded.CallEnd, "Recusar", palette.accentCrimson, palette) { bridge.hangUpOrReject() }
                    LabeledAction(Icons.Rounded.Call, "Atender", palette.accentEmerald, palette) { bridge.answer() }
                } else {
                    LabeledAction(
                        if (bt.micMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                        if (bt.micMuted) "Mic mudo" else "Microfone",
                        if (bt.micMuted) palette.accentAmber else palette.surfaceElevated,
                        palette
                    ) { bridge.toggleMicMute() }
                    LabeledAction(Icons.Rounded.PhoneAndroid, "Voz no celular", palette.surfaceElevated, palette) { bridge.switchVoiceToPhone() }
                    LabeledAction(Icons.Rounded.CallEnd, "Desligar", palette.accentCrimson, palette) { bridge.hangUpOrReject() }
                }
            }
        }
    }
}

@Composable
private fun LabeledAction(icon: ImageVector, label: String, bg: Color, palette: CentralisPalette, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        RoundAction(icon, label, bg, if (bg == palette.surfaceElevated) palette.textPrimary else palette.onAccent, 88, true, onClick)
        Spacer(Modifier.height(8.dp))
        Text(label, style = MaterialTheme.typography.titleSmall, color = palette.textSecondary)
    }
}

@Composable
private fun RoundAction(
    icon: ImageVector,
    description: String,
    bg: Color,
    tint: Color,
    sizeDp: Int,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(if (enabled) bg else bg.copy(alpha = 0.35f))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, description, tint = tint, modifier = Modifier.size((sizeDp * 0.45f).dp))
    }
}

@Composable
private fun Card(palette: CentralisPalette, modifier: Modifier = Modifier.fillMaxWidth(), content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .then(automotiveCarbonModifier(RoundedCornerShape(22.dp)))
            .padding(20.dp),
        content = content
    )
}

private fun formatClock(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return String.format(Locale.US, "%d:%02d", total / 60, total % 60)
}
