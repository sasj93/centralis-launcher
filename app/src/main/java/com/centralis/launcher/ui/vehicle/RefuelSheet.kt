package com.centralis.launcher.ui.vehicle

import com.centralis.launcher.ui.theme.onAccent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.centralis.launcher.core.obd.FuelLedgerState
import com.centralis.launcher.core.obd.PumpFuel
import com.centralis.launcher.core.obd.RefuelPrompt
import com.centralis.launcher.ui.theme.LocalCentralisPalette
import java.util.Locale
import kotlin.math.roundToInt

/** Last distinct prices paid for [fuel], newest first (the "history buttons"). */
fun recentPrices(ledger: FuelLedgerState, fuel: PumpFuel, max: Int = 4): List<Double> =
    ledger.history.filter { it.fuel == fuel }.mapNotNull { it.pricePerLiter }
        .map { (it * 100).roundToInt() / 100.0 }.distinct().take(max)

/**
 * Fill-up form built for the car: fuel type, a price from the history buttons, litres already
 * filled in from the tank sensor (adjustable with +/-), "full tank" and the total. 2–3 taps.
 */
@Composable
fun RefuelSheet(
    prompt: RefuelPrompt?,
    ledger: FuelLedgerState,
    defaultFuel: PumpFuel,
    tankLiters: Float,
    /** Price configured in the app: offered as a button while there is no fill-up history yet. */
    fallbackPrice: Double? = null,
    onDismiss: () -> Unit,
    onSave: (liters: Double, fuel: PumpFuel, fullTank: Boolean, pricePerLiter: Double?) -> Unit
) {
    val p = LocalCentralisPalette.current
    var fuel by remember { mutableStateOf(defaultFuel) }
    fun pricesFor(f: PumpFuel) = recentPrices(ledger, f).ifEmpty { listOfNotNull(fallbackPrice?.takeIf { f == defaultFuel }) }
    var price by remember { mutableStateOf(pricesFor(defaultFuel).firstOrNull()) }
    var otherPrice by remember { mutableStateOf(false) }
    var priceText by remember { mutableStateOf("") }
    var litersText by remember { mutableStateOf(prompt?.let { String.format(Locale.US, "%.1f", it.estimatedLiters) } ?: "") }
    var full by remember { mutableStateOf(prompt?.looksFull ?: true) }
    val liters = litersText.replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.5..120.0 }
    val effectivePrice = if (otherPrice) priceText.replace(',', '.').toDoubleOrNull()?.takeIf { it in 1.0..20.0 } else price

    fun bump(delta: Double) {
        val v = ((liters ?: 0.0) + delta).coerceIn(0.0, tankLiters.toDouble() + 5)
        litersText = String.format(Locale.US, "%.1f", v)
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(0.92f),
            shape = RoundedCornerShape(24.dp),
            color = p.surfaceElevated,
            border = BorderStroke(1.dp, p.rimHairline)
        ) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Column {
                    Text(
                        if (prompt != null) "Abastecimento detectado" else "Registrar abastecimento",
                        fontSize = 26.sp, fontWeight = FontWeight.Bold, color = p.textPrimary
                    )
                    if (prompt != null) {
                        Text(
                            "Tanque subiu de ${prompt.levelBefore.roundToInt()}% para ${prompt.levelAfter.roundToInt()}% " +
                                "(≈ ${String.format(Locale.US, "%.1f", prompt.estimatedLiters)} L de $tankLiters L)",
                            fontSize = 15.sp, color = p.textSecondary
                        )
                    }
                }

                // 1. Fuel
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PumpFuel.entries.forEach { f ->
                        BigChoice(f.label, selected = fuel == f, modifier = Modifier.weight(1f)) {
                            fuel = f
                            price = pricesFor(f).firstOrNull()
                            otherPrice = false
                        }
                    }
                }

                // 2. Price: history buttons + "outro"
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Preço por litro", fontSize = 15.sp, color = p.textSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        pricesFor(fuel).forEach { pr ->
                            BigChoice(
                                String.format(Locale("pt", "BR"), "R$ %.2f", pr),
                                selected = !otherPrice && price == pr,
                                modifier = Modifier.weight(1f)
                            ) { price = pr; otherPrice = false }
                        }
                        BigChoice("Outro", selected = otherPrice, modifier = Modifier.weight(1f)) { otherPrice = true }
                    }
                    if (otherPrice) {
                        OutlinedTextField(
                            value = priceText,
                            onValueChange = { v -> priceText = v.filter { it.isDigit() || it == ',' || it == '.' }.take(5) },
                            singleLine = true, prefix = { Text("R$ ") }, placeholder = { Text("6,29") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // 3. Litres (pre-filled from the tank sensor) + full tank
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (prompt != null) "Litros (estimado pelo sensor do tanque — corrija se a bomba mostrou outro valor)" else "Litros",
                        fontSize = 15.sp, color = p.textSecondary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        StepButton("−1") { bump(-1.0) }
                        StepButton("−0,1") { bump(-0.1) }
                        OutlinedTextField(
                            value = litersText,
                            onValueChange = { v -> litersText = v.filter { it.isDigit() || it == ',' || it == '.' }.take(5) },
                            singleLine = true, suffix = { Text("L") },
                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold, color = p.textPrimary),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                        StepButton("+0,1") { bump(0.1) }
                        StepButton("+1") { bump(1.0) }
                    }
                    BigChoice(
                        if (full) "✓ Completei o tanque" else "Não completei o tanque",
                        selected = full, modifier = Modifier.fillMaxWidth()
                    ) { full = !full }
                }

                // Total + actions
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (liters != null && effectivePrice != null)
                            String.format(Locale("pt", "BR"), "Total: R$ %.2f", liters * effectivePrice) else " ",
                        fontSize = 22.sp, fontWeight = FontWeight.Bold, color = p.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = onDismiss, border = BorderStroke(1.dp, p.rimHairline), modifier = Modifier.height(56.dp)) {
                        Text(if (prompt != null) "Não abasteci" else "Cancelar", fontSize = 17.sp, color = p.textPrimary)
                    }
                    Spacer(Modifier.width(12.dp))
                    Button(
                        enabled = liters != null,
                        onClick = { onSave(liters!!, fuel, full, effectivePrice) },
                        colors = ButtonDefaults.buttonColors(containerColor = p.accentEmerald),
                        modifier = Modifier.height(56.dp)
                    ) { Text("Salvar", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = LocalCentralisPalette.current.onAccent) }
                }
            }
        }
    }
}

@Composable
private fun BigChoice(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalCentralisPalette.current
    Box(
        modifier = modifier
            .height(58.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) p.accentEmerald.copy(alpha = 0.22f) else p.surfaceCard)
            .border(2.dp, if (selected) p.accentEmerald else p.rimHairline, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, fontSize = 18.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) p.accentEmerald else p.textPrimary, maxLines = 1)
    }
}

@Composable
private fun StepButton(label: String, onClick: () -> Unit) {
    val p = LocalCentralisPalette.current
    Box(
        modifier = Modifier
            .height(58.dp)
            .widthIn(min = 64.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(p.surfaceCard)
            .border(1.dp, p.rimHairline, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) { Text(label, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = p.textPrimary) }
}
