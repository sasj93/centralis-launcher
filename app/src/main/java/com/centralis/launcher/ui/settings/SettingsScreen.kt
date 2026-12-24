package com.centralis.launcher.ui.settings

import com.centralis.launcher.ui.theme.onAccent
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.centralis.launcher.core.embed.AppSlotCategory
import com.centralis.launcher.core.prefs.DriverSide
import com.centralis.launcher.core.prefs.InternalSlotIds
import com.centralis.launcher.core.prefs.SpeedUnit
import com.centralis.launcher.core.prefs.ThemeMode
import com.centralis.launcher.ui.CockpitViewModel
import com.centralis.launcher.ui.theme.LocalCentralisPalette
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(viewModel: CockpitViewModel) {
    val palette = LocalCentralisPalette.current
    var section by remember { mutableIntStateOf(0) }
    val categories = listOf(
        "Central, admin e Termux",
        "Aplicativos embutidos",
        "Janela e sobreposição",
        "Relógio offline",
        "Aparência e cockpit",
        "Desempenho e memória"
    )

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 8.dp, end = 14.dp, bottom = 14.dp, top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            modifier = Modifier
                .width(250.dp)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text("Ajustes", style = MaterialTheme.typography.headlineSmall, color = palette.textPrimary, modifier = Modifier.padding(start = 16.dp, bottom = 8.dp))
            categories.forEachIndexed { idx, title ->
                val active = section == idx
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (active) palette.accentCyan.copy(alpha = 0.16f) else Color.Transparent)
                        .clickable { section = idx }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) palette.accentCyan else palette.textPrimary,
                        maxLines = 1
                    )
                }
            }
        }

        Surface(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            shape = RoundedCornerShape(22.dp),
            color = palette.surfaceCard,
            border = if (palette.isDark) null else BorderStroke(1.dp, palette.rimHairline)
        ) {
            Box(modifier = Modifier.padding(22.dp)) {
                when (section) {
                    0 -> AdminAndTermuxPane(viewModel)
                    1 -> EmbeddedSlotsPane(viewModel)
                    2 -> WindowOverlayPane(viewModel)
                    3 -> OfflineClockPane(viewModel)
                    4 -> AppearancePane(viewModel)
                    5 -> PerformanceRamPane(viewModel)
                }
            }
        }
    }
}

@Composable
private fun AdminAndTermuxPane(viewModel: CockpitViewModel) {
    val context = LocalContext.current
    val palette = LocalCentralisPalette.current
    val settings by viewModel.settings.collectAsState()
    val admin by viewModel.adminManager.status.collectAsState()
    val bridge by viewModel.termuxBridge.status.collectAsState()

    var pubKeyInput by remember(settings.termuxSshPubKey) { mutableStateOf(settings.termuxSshPubKey) }
    var brightnessSlider by remember(admin.screenBrightness0To255) { mutableFloatStateOf(admin.screenBrightness0To255.toFloat()) }

    LaunchedEffect(Unit) {
        viewModel.adminManager.refresh()
        viewModel.termuxBridge.refreshStatus(settings.termuxSshPubKey)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // BLOCO 1: Direitos Administrativos da Central
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Direitos Administrativos da Central", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                Text(
                    "Permissões concedidas: ${admin.grantedCount}/${admin.totalChecklistCount}" +
                        (if (admin.hasRootBinary) " • Root detectado" else "") +
                        (if (admin.hasShizukuInstalled) " • Shizuku detectado" else ""),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (admin.grantedCount >= 5) palette.accentEmerald else palette.accentAmber
                )
            }
            OutlinedButton(
                onClick = {
                    viewModel.adminManager.refresh()
                    viewModel.termuxBridge.refreshStatus(pubKeyInput)
                },
                border = BorderStroke(1.dp, palette.rimHairline)
            ) {
                Text("Atualizar", color = palette.textPrimary)
            }
        }

        PermissionRow(
            title = "Administrador do Dispositivo (Device Admin)",
            subtitle = "Controle administrativo da central, bloqueio de tela e políticas do sistema",
            granted = admin.isDeviceAdmin,
            onAction = { viewModel.adminManager.requestDeviceAdmin() }
        )
        PermissionRow(
            title = "Launcher Padrão (Início / Home)",
            subtitle = "Abre a Centralis automaticamente ao ligar a central",
            granted = admin.isDefaultHomeLauncher,
            onAction = { viewModel.adminManager.openHomeLauncherSettings() }
        )
        PermissionRow(
            title = "Alterar Configurações do Sistema (WRITE_SETTINGS)",
            subtitle = "Permite controlar brilho real, modo tela e rotação da central",
            granted = admin.canWriteSystemSettings,
            onAction = { viewModel.adminManager.requestWriteSettings() }
        )
        PermissionRow(
            title = "Sobrepor Outros Apps (Overlay)",
            subtitle = "Barra flutuante do Cockpit sobre apps de vídeo/rádio externos",
            granted = admin.canDrawOverlays,
            onAction = { viewModel.adminManager.requestOverlayPermission() }
        )
        PermissionRow(
            title = "Acesso a Notificações & Mídia",
            subtitle = "Controla capas, play/pause e comandos do volante com qualquer player",
            granted = admin.hasNotificationAccess,
            onAction = { viewModel.adminManager.openNotificationListenerSettings() }
        )
        PermissionRow(
            title = "Estatísticas de Uso de Apps",
            subtitle = "Gerenciamento avançado de apps abertos e otimização de memória",
            granted = admin.hasUsageStatsAccess,
            onAction = { viewModel.adminManager.openUsageAccessSettings() }
        )
        PermissionRow(
            title = "Bateria Sem Restrições",
            subtitle = "Impede o Android da central de encerrar o OBD-II, GPS ou barra em segundo plano",
            granted = admin.isIgnoringBatteryOptimizations,
            onAction = { viewModel.adminManager.requestIgnoreBatteryOptimizations() }
        )

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = palette.surfaceCard,
            border = BorderStroke(1.dp, palette.rimHairline)
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Brilho Real da Central: ${(brightnessSlider * 100f / 255f).roundToInt()}%",
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.textPrimary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { viewModel.adminManager.lockScreenIfAdmin() },
                            border = BorderStroke(1.dp, palette.rimHairline)
                        ) {
                            Text("Bloquear Tela", color = palette.textPrimary)
                        }
                        if (admin.hasRootBinary) {
                            OutlinedButton(
                                onClick = {
                                    val ok = viewModel.adminManager.enableFreeformIfRoot()
                                    Toast.makeText(
                                        context,
                                        if (ok) "Freeform ativado via Root!" else "Falha ao executar su",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                border = BorderStroke(1.dp, palette.accentEmerald.copy(alpha = 0.6f))
                            ) {
                                Text("Ativar Freeform (Root)", color = palette.accentEmerald)
                            }
                        }
                    }
                }
                Slider(
                    value = brightnessSlider,
                    onValueChange = { brightnessSlider = it },
                    onValueChangeFinished = { viewModel.adminManager.setSystemBrightness(brightnessSlider.roundToInt()) },
                    valueRange = 15f..255f,
                    colors = SliderDefaults.colors(thumbColor = palette.accentCyan, activeTrackColor = palette.accentCyan)
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // BLOCO 2: Ponte Online Termux + SSH + Tailscale
        Text("Ponte Remota Online (Termux + SSH + Tailscale)", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
        Text(
            "Mantém o acesso SSH da central disponível pela internet (Wi-Fi ou 4G) com chave pública criptografada + VPN Tailscale, permitindo manutenção e deploy direto sem cabos.",
            style = MaterialTheme.typography.bodySmall,
            color = palette.textSecondary
        )

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = palette.surfaceCard,
            border = BorderStroke(1.dp, if (bridge.sshPortOpen && bridge.tailscaleIp.isNotBlank()) palette.accentEmerald else palette.rimHairline)
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatusChip("Termux", if (bridge.termuxInstalled) "Instalado" else "Ausente", bridge.termuxInstalled)
                    StatusChip("Tailscale", if (bridge.tailscaleInstalled) "Instalado" else "Ausente", bridge.tailscaleInstalled)
                    StatusChip("SSH :8022", if (bridge.sshPortOpen) "Online" else "Fechado", bridge.sshPortOpen)
                }
                Text(
                    text = "IP Tailscale: ${bridge.tailscaleIp.ifBlank { "Aguardando conexão" }}  •  IP Wi-Fi: ${bridge.lanIp.ifBlank { "--" }}",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.accentCyan
                )
                Text(
                    text = "Comando para conectar do PC: ${bridge.sshConnectCommand.ifBlank { "ssh -p 8022 <IP-TAILSCALE>" }}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = palette.accentEmerald
                )
                if (bridge.lastMessage.isNotBlank()) {
                    Text(bridge.lastMessage, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                }
            }
        }

        SettingToggleRow(
            title = "Manter Ponte SSH Ativa ao Iniciar (termux-wake-lock)",
            subtitle = "Reabre o servidor SSH :8022 em segundo plano automaticamente sempre que a Centralis iniciar e pede ao Tailscale, se instalado, para conectar",
            checked = settings.termuxAutoKeepAlive
        ) { viewModel.setTermuxAutoKeepAlive(it) }

        OutlinedTextField(
            value = pubKeyInput,
            onValueChange = {
                pubKeyInput = it
                viewModel.setTermuxSshPubKey(it)
            },
            label = { Text("Chave Pública SSH do PC (~/.ssh/id_ed25519.pub)") },
            singleLine = false,
            maxLines = 2,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = palette.accentCyan,
                unfocusedBorderColor = palette.rimHairline,
                focusedTextColor = palette.textPrimary,
                unfocusedTextColor = palette.textPrimary
            ),
            modifier = Modifier.fillMaxWidth()
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { viewModel.termuxBridge.copySetupScriptToClipboard(pubKeyInput) },
                colors = ButtonDefaults.buttonColors(containerColor = palette.accentCyan)
            ) {
                Text("1. Copiar Script Termux", color = LocalCentralisPalette.current.onAccent, fontWeight = FontWeight.Bold)
            }
            Button(
                onClick = { viewModel.termuxBridge.launchTermuxRunCommand(pubKeyInput) },
                colors = ButtonDefaults.buttonColors(containerColor = palette.accentEmerald)
            ) {
                Text("2. Executar no Termux", color = Color(0xFF041409), fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = { viewModel.termuxBridge.copySshCommandToClipboard() },
                border = BorderStroke(1.dp, palette.rimHairline)
            ) {
                Text("Copiar SSH", color = palette.textPrimary)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { viewModel.termuxBridge.openTermux() },
                border = BorderStroke(1.dp, palette.rimHairline)
            ) {
                Text(if (bridge.termuxInstalled) "Abrir Termux" else "Baixar Termux (F-Droid)", color = palette.textPrimary)
            }
            OutlinedButton(
                onClick = { viewModel.termuxBridge.openTailscale() },
                border = BorderStroke(1.dp, palette.rimHairline)
            ) {
                Text(if (bridge.tailscaleInstalled) "Abrir Tailscale" else "Instalar Tailscale", color = palette.textPrimary)
            }
            OutlinedButton(
                onClick = { viewModel.termuxBridge.openVpnSettings() },
                border = BorderStroke(1.dp, palette.rimHairline)
            ) {
                Text("VPN Sempre Ativa", color = palette.accentAmber)
            }
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    onAction: () -> Unit
) {
    val palette = LocalCentralisPalette.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = palette.surfaceCard,
        border = BorderStroke(1.dp, if (granted) palette.accentEmerald.copy(alpha = 0.45f) else palette.rimHairline),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onAction)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
            }
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background((if (granted) palette.accentEmerald else palette.accentAmber).copy(alpha = 0.16f))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(
                    text = if (granted) "ATIVA" else "CONCEDER",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (granted) palette.accentEmerald else palette.accentAmber
                )
            }
        }
    }
}

@Composable
private fun StatusChip(label: String, value: String, ok: Boolean) {
    val palette = LocalCentralisPalette.current
    val tone = if (ok) palette.accentEmerald else palette.accentAmber
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(tone.copy(alpha = 0.15f))
            .border(1.dp, tone.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text("$label: $value", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = tone)
    }
}

@Composable
private fun EmbeddedSlotsPane(viewModel: CockpitViewModel) {
    val palette = LocalCentralisPalette.current
    val settings by viewModel.settings.collectAsState()
    val installedApps by viewModel.embeddedAppManager.installedApps.collectAsState()
    var activePickerSlot by remember { mutableStateOf<AppSlotCategory?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Slots de Aplicativos Embutidos", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
        Text(
            "Defina qual app abre dentro do palco da Centralis em cada função multimídia.",
            style = MaterialTheme.typography.bodyMedium,
            color = palette.textSecondary
        )

        SlotConfigRow("Música", viewModel.embeddedAppManager.getAppLabel(settings.musicPackage)) {
            activePickerSlot = AppSlotCategory.MUSIC
        }
        SlotConfigRow("Rádio", viewModel.embeddedAppManager.getAppLabel(settings.radioPackage)) {
            activePickerSlot = AppSlotCategory.RADIO
        }
        SlotConfigRow("Navegação", viewModel.embeddedAppManager.getAppLabel(settings.navPackage)) {
            activePickerSlot = AppSlotCategory.NAVIGATION
        }
        SlotConfigRow("Streaming de Vídeo Principal", viewModel.embeddedAppManager.getAppLabel(settings.videoPrimaryPackage)) {
            activePickerSlot = AppSlotCategory.VIDEO
        }
    }

    activePickerSlot?.let { slot ->
        AlertDialog(
            onDismissRequest = { activePickerSlot = null },
            title = { Text("Selecionar App de ${slot.label}") },
            text = {
                LazyColumn(modifier = Modifier.height(300.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val internalOption = when (slot) {
                        AppSlotCategory.MUSIC -> InternalSlotIds.NONE to "Nenhum (controlar o player que estiver tocando)"
                        AppSlotCategory.NAVIGATION -> null
                        AppSlotCategory.RADIO -> InternalSlotIds.RADIO to "Sintonizador Centralis FM/Web"
                        AppSlotCategory.VIDEO -> null
                    }
                    if (internalOption != null) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = palette.accentEmerald.copy(alpha = 0.16f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.embeddedAppManager.assignSlot(slot, internalOption.first)
                                        activePickerSlot = null
                                    }
                            ) {
                                Text(
                                    text = internalOption.second,
                                    color = palette.accentEmerald,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }
                    items(installedApps, key = { it.packageName }) { app ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = palette.surfaceCard,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.embeddedAppManager.assignSlot(slot, app.packageName)
                                    activePickerSlot = null
                                }
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(app.label, color = palette.textPrimary, fontWeight = FontWeight.Medium)
                                Text(app.packageName, style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { activePickerSlot = null }) { Text("Cancelar") } }
        )
    }
}

@Composable
private fun SlotConfigRow(title: String, currentValue: String, onPick: () -> Unit) {
    val palette = LocalCentralisPalette.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = palette.surfaceCard,
        border = BorderStroke(1.dp, palette.rimHairline),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPick)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(title, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                Text(currentValue, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = palette.textPrimary)
            }
            Text("Alterar", style = MaterialTheme.typography.labelMedium, color = palette.accentCyan)
        }
    }
}

@Composable
private fun WindowOverlayPane(viewModel: CockpitViewModel) {
    val context = LocalContext.current
    val palette = LocalCentralisPalette.current
    val settings by viewModel.settings.collectAsState()
    val env by viewModel.embeddedAppManager.envStatus.collectAsState()

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Modo Janela & Barra Cockpit", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)

        SettingToggleRow(
            "Lançar apps externos nas dimensões do Palco (Freeform)",
            "Status do sistema: ${if (env.freeformEnabledInSystem) "Habilitado" else "Desabilitado"}",
            settings.freeformEmbedEnabled
        ) { viewModel.setFreeformEmbedEnabled(it) }

        SettingToggleRow(
            "Barra Cockpit flutuante sobre apps externos",
            "Permissão Overlay: ${if (env.overlayPermissionGranted) "Concedida" else "Necessária"}",
            settings.overlayBarEnabled
        ) { viewModel.setOverlayBarEnabled(it) }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(intent) }
                },
                colors = ButtonDefaults.buttonColors(containerColor = palette.accentCyan)
            ) {
                Text("Permissão Overlay", color = LocalCentralisPalette.current.onAccent, fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                },
                border = BorderStroke(1.dp, palette.rimHairline)
            ) {
                Text("Acesso Mídia (${if (env.mediaListenerGranted) "OK" else "Ativar"})", color = palette.textPrimary)
            }
        }

        Surface(shape = RoundedCornerShape(12.dp), color = palette.surfaceCard, border = BorderStroke(1.dp, palette.rimHairline)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Ativação Freeform via ADB (sem root):", style = MaterialTheme.typography.labelMedium, color = palette.accentAmber)
                Text(
                    "adb shell settings put global enable_freeform_support 1",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textPrimary
                )
            }
        }
    }
}

@Composable
private fun OfflineClockPane(viewModel: CockpitViewModel) {
    val palette = LocalCentralisPalette.current
    val clock by viewModel.clockEngine.clockState.collectAsState()
    val settings by viewModel.settings.collectAsState()

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Relógio Offline & Fuso Horário", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
        Surface(shape = RoundedCornerShape(14.dp), color = palette.surfaceCard, border = BorderStroke(1.dp, palette.rimHairline)) {
            Row(modifier = Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text("${clock.timeText}:${clock.secondsText}  (${clock.dateText})", style = MaterialTheme.typography.headlineMedium, color = palette.accentEmerald)
                    Text("Fonte ativa: ${clock.syncSource.label} • TZ: ${clock.timeZoneId}", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { viewModel.setManualClockOffsetMs(settings.manualClockOffsetMs - 3_600_000L) }) { Text("-1h") }
                    OutlinedButton(onClick = { viewModel.setManualClockOffsetMs(0L) }) { Text("Auto") }
                    OutlinedButton(onClick = { viewModel.setManualClockOffsetMs(settings.manualClockOffsetMs + 3_600_000L) }) { Text("+1h") }
                }
            }
        }

        SettingToggleRow("Formato 24 horas", "Desmarque para 12h AM/PM", settings.clock24h) { viewModel.setClock24h(it) }
        SettingToggleRow("Sincronizar relógio do sistema Android (requer Root)", "Escreve data/hora via GPS NMEA quando houver root", settings.rootClockSyncEnabled) {
            viewModel.setRootClockSync(it)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("America/Sao_Paulo", "America/Belem", "America/Manaus", "America/Cuiaba").forEach { tz ->
                val active = settings.timeZoneId == tz
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) palette.accentCyan.copy(alpha = 0.2f) else palette.surfaceCard)
                        .border(1.dp, if (active) palette.accentCyan else palette.rimHairline, RoundedCornerShape(10.dp))
                        .clickable { viewModel.setTimeZoneId(tz) }
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Text(tz.substringAfter('/'), style = MaterialTheme.typography.labelMedium, color = if (active) palette.accentCyan else palette.textPrimary)
                }
            }
        }
    }
}

@Composable
private fun AppearancePane(viewModel: CockpitViewModel) {
    val context = LocalContext.current
    val palette = LocalCentralisPalette.current
    val settings by viewModel.settings.collectAsState()

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Aparência & Cockpit", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { mode ->
                val active = settings.themeMode == mode
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) palette.accentCyan.copy(alpha = 0.2f) else palette.surfaceCard)
                        .border(1.dp, if (active) palette.accentCyan else palette.rimHairline, RoundedCornerShape(10.dp))
                        .clickable { viewModel.setThemeMode(mode) }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    val label = when (mode) {
                        ThemeMode.AUTO_SOLAR -> "Automático (Farol + Sol)"
                        ThemeMode.OBSIDIAN_NIGHT -> "Sempre Escuro"
                        ThemeMode.TITANIUM_DAY -> "Sempre Claro"
                    }
                    Text(label, style = MaterialTheme.typography.labelMedium, color = if (active) palette.accentCyan else palette.textPrimary)
                }
            }
        }
        val headlight by viewModel.headlightMonitor.state.collectAsState()
        Text(
            text = when (headlight.headlightsOn) {
                true -> "● Farol ACESO — tema escuro ativo (sinal ILL da Topway)"
                false -> "○ Farol apagado — tema segue o horário do sol"
                null -> "Sinal do farol indisponível — usando nascer/pôr do sol"
            },
            style = MaterialTheme.typography.labelMedium,
            color = if (headlight.headlightsOn == true) palette.accentCyan else palette.textMuted
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DriverSide.entries.forEach { side ->
                val active = settings.driverSide == side
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) palette.accentEmerald.copy(alpha = 0.2f) else palette.surfaceCard)
                        .border(1.dp, if (active) palette.accentEmerald else palette.rimHairline, RoundedCornerShape(10.dp))
                        .clickable { viewModel.setDriverSide(side) }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text(
                        if (side == DriverSide.LEFT) "Volante Esquerda (Barra Esq.)" else "Volante Direita (Barra Dir.)",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (active) palette.accentEmerald else palette.textPrimary
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SpeedUnit.entries.forEach { unit ->
                val active = settings.speedUnit == unit
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) palette.accentCyan.copy(alpha = 0.2f) else palette.surfaceCard)
                        .border(1.dp, if (active) palette.accentCyan else palette.rimHairline, RoundedCornerShape(10.dp))
                        .clickable { viewModel.setSpeedUnit(unit) }
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Text(unit.name, style = MaterialTheme.typography.labelMedium, color = if (active) palette.accentCyan else palette.textPrimary)
                }
            }
        }
        Button(
            onClick = {
                runCatching {
                    context.startActivity(Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = palette.accentCyan)
        ) {
            Text("Definir Centralis como Launcher Padrão", color = LocalCentralisPalette.current.onAccent, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun PerformanceRamPane(viewModel: CockpitViewModel) {
    val palette = LocalCentralisPalette.current
    val mem by viewModel.memoryOptimizer.snapshot.collectAsState()
    val settings by viewModel.settings.collectAsState()

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Desempenho & Otimização de RAM", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
        Surface(shape = RoundedCornerShape(14.dp), color = palette.surfaceCard, border = BorderStroke(1.dp, palette.rimHairline)) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    String.format(Locale.US, "Centralis PSS: %.1f MB  •  JVM Heap: %.1f / %.0f MB", mem.appPssMb, mem.jvmUsedMb, mem.jvmMaxMb),
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.accentCyan
                )
                Text(
                    "Dispositivo: ${mem.deviceFreeMb} MB livres de ${mem.deviceTotalMb} MB (${mem.deviceUsedPercent}% em uso)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
            }
        }
        SettingToggleRow("Modo Ultra-Leve (< 2 GB RAM)", "Mantém cache mínimo de ícones, imagens RGB_565 e limpa buffers ao sair", settings.lowRamStrictMode) {
            viewModel.setLowRamStrict(it)
        }
        Button(
            onClick = { viewModel.memoryOptimizer.trimNow() },
            colors = ButtonDefaults.buttonColors(containerColor = palette.accentEmerald)
        ) {
            Text("Limpar Caches & Otimizar RAM Agora", color = Color(0xFF041409), fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val palette = LocalCentralisPalette.current
    Surface(shape = RoundedCornerShape(14.dp), color = palette.surfaceCard, border = BorderStroke(1.dp, palette.rimHairline)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}
