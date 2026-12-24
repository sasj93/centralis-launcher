package com.centralis.launcher.ui.embed

import com.centralis.launcher.ui.theme.onAccent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.centralis.launcher.core.embed.AppSlotCategory
import com.centralis.launcher.core.prefs.InternalSlotIds
import com.centralis.launcher.ui.CockpitTab
import com.centralis.launcher.ui.CockpitViewModel
import com.centralis.launcher.ui.theme.LocalCentralisPalette

@Composable
fun EmbeddedStageScreen(
    viewModel: CockpitViewModel,
    slotTab: CockpitTab
) {
    val settings by viewModel.settings.collectAsState()

    when (slotTab) {
        CockpitTab.MUSIC -> {
            if (settings.musicPackage.isBlank() || settings.musicPackage.startsWith("internal://")) {
                ActivePlayerPanel(viewModel)
            } else {
                ExternalAppStageHost(
                    viewModel = viewModel,
                    slotTitle = "App de Música Embutido",
                    packageName = settings.musicPackage,
                    fallbackLabel = "Controlar o player ativo",
                    onFallbackToInternal = {
                        viewModel.embeddedAppManager.assignSlot(AppSlotCategory.MUSIC, InternalSlotIds.NONE)
                    }
                )
            }
        }

        CockpitTab.VIDEO -> VideoStageScreen(viewModel)
        else -> Unit
    }
}

@Composable
fun ExternalAppStageHost(
    viewModel: CockpitViewModel,
    slotTitle: String,
    packageName: String,
    fallbackLabel: String,
    onFallbackToInternal: () -> Unit
) {
    val palette = LocalCentralisPalette.current
    val envStatus by viewModel.embeddedAppManager.envStatus.collectAsState()
    val bounds by viewModel.embeddedAppManager.stageBoundsPx.collectAsState()
    val launchMsg by viewModel.embeddedAppManager.lastLaunchMessage.collectAsState()
    val appLabel = viewModel.embeddedAppManager.getAppLabel(packageName)
    val iconBitmap = remember(packageName) { viewModel.embeddedAppManager.loadAppIcon(packageName) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = slotTitle,
                    style = MaterialTheme.typography.headlineMedium,
                    color = palette.textPrimary
                )
                Text(
                    text = "Área do Palco medida: ${bounds?.width() ?: 0} × ${bounds?.height() ?: 0} px",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
            }
            OutlinedButton(
                onClick = onFallbackToInternal,
                border = BorderStroke(1.dp, palette.rimHairline)
            ) {
                Icon(Icons.Rounded.SwapHoriz, contentDescription = null, tint = palette.accentCyan)
                Spacer(modifier = Modifier.size(6.dp))
                Text(fallbackLabel, color = palette.textPrimary)
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = palette.surfaceElevated,
            border = BorderStroke(1.dp, palette.rimHairline)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(palette.surfaceCard)
                            .border(1.dp, palette.rimHairline, RoundedCornerShape(18.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (iconBitmap != null) {
                            Image(
                                bitmap = iconBitmap,
                                contentDescription = appLabel,
                                modifier = Modifier.size(56.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Apps,
                                contentDescription = null,
                                tint = palette.accentCyan,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = appLabel,
                            style = MaterialTheme.typography.titleLarge,
                            color = palette.textPrimary
                        )
                        Text(
                            text = packageName,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textMuted
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (envStatus.freeformEnabledInSystem) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = if (envStatus.freeformEnabledInSystem) palette.accentEmerald else palette.accentAmber,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (envStatus.freeformEnabledInSystem) {
                                    "Modo Freeform ativo: abrirá dentro do palco"
                                } else {
                                    "Barra Cockpit Overlay: ${if (envStatus.overlayPermissionGranted) "Ativa" else "Permissão pendente"}"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.textSecondary
                            )
                        }
                        if (!launchMsg.isNullOrBlank()) {
                            Text(
                                text = launchMsg!!,
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.accentCyan
                            )
                        }
                    }
                }

                Button(
                    onClick = { viewModel.launchExternalPackage(packageName) },
                    modifier = Modifier.height(54.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accentCyan)
                ) {
                    Icon(Icons.Rounded.OpenInNew, contentDescription = null, tint = LocalCentralisPalette.current.onAccent)
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = "Abrir Embutido",
                        fontWeight = FontWeight.Bold,
                        color = LocalCentralisPalette.current.onAccent
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Dica: Em Ajustes → Modo Janela você ativa o Freeform e a Barra Cockpit Persistente.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.textMuted
            )
            OutlinedButton(
                onClick = { viewModel.selectTab(CockpitTab.SETTINGS) },
                border = BorderStroke(1.dp, palette.rimHairline)
            ) {
                Text("Configurar Slots", color = palette.accentCyan)
            }
        }
    }
}

@Composable
private fun VideoStageScreen(viewModel: CockpitViewModel) {
    val palette = LocalCentralisPalette.current
    val settings by viewModel.settings.collectAsState()
    val installedApps by viewModel.embeddedAppManager.installedApps.collectAsState()
    val envStatus by viewModel.embeddedAppManager.envStatus.collectAsState()
    val telemetry by viewModel.telemetryEngine.state.collectAsState()

    val detectedVideoApps = remember(installedApps) {
        installedApps.filter { it.isVideoCandidate }
    }
    val pinnedInfos = remember(settings.videoPinnedPackages, installedApps) {
        settings.videoPinnedPackages.mapNotNull { pkg ->
            installedApps.firstOrNull { it.packageName == pkg }
        }
    }
    val displayList = (pinnedInfos + detectedVideoApps).distinctBy { it.packageName }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.accentCyan.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.OndemandVideo, contentDescription = null, tint = palette.accentCyan)
                }
                Column {
                    Text(
                        text = "Streaming de Vídeo Embutido",
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.textPrimary
                    )
                    Text(
                        text = if (envStatus.freeformEnabledInSystem) {
                            "Janela Freeform ativa • Mantém barra lateral e telemetria"
                        } else {
                            "Use a aba Apps para fixar qualquer app de vídeo ou IPTV aqui"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary
                    )
                }
            }

            if (telemetry.speedKmh > 12f) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = palette.accentAmber.copy(alpha = 0.18f),
                    border = BorderStroke(1.dp, palette.accentAmber)
                ) {
                    Text(
                        text = "Veículo em movimento (${telemetry.speedKmh.toInt()} km/h)",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.accentAmber,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
        }

        if (displayList.isEmpty()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                shape = RoundedCornerShape(18.dp),
                color = palette.surfaceElevated,
                border = BorderStroke(1.dp, palette.rimHairline)
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AddCircleOutline,
                        contentDescription = null,
                        tint = palette.accentCyan,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Nenhum app de vídeo fixado ainda",
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.textPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Segure em qualquer app na gaveta de Apps para defini-lo como Streaming de Vídeo.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = { viewModel.selectTab(CockpitTab.APPS) },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accentCyan)
                    ) {
                        Text("Escolher na Gaveta de Apps", color = LocalCentralisPalette.current.onAccent, fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 185.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(displayList, key = { it.packageName }) { app ->
                    val isPrimary = settings.videoPrimaryPackage == app.packageName
                    val iconBmp = remember(app.packageName) {
                        viewModel.embeddedAppManager.loadAppIcon(app.packageName)
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (isPrimary) palette.accentCyan.copy(alpha = 0.14f) else palette.surfaceElevated,
                        border = BorderStroke(1.dp, if (isPrimary) palette.accentCyan else palette.rimHairline),
                        modifier = Modifier
                            .height(124.dp)
                            .clickable {
                                viewModel.setVideoPrimary(app.packageName)
                                viewModel.launchExternalPackage(app.packageName)
                            }
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (iconBmp != null) {
                                    Image(
                                        bitmap = iconBmp,
                                        contentDescription = app.label,
                                        modifier = Modifier
                                            .size(42.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                    )
                                } else {
                                    Icon(Icons.Rounded.OndemandVideo, contentDescription = null, tint = palette.accentCyan)
                                }
                                if (isPrimary) {
                                    Text(
                                        text = "PRINCIPAL",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.accentCyan
                                    )
                                }
                            }
                            Column {
                                Text(
                                    text = app.label,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Abrir dentro do palco",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textSecondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Music tab without a chosen app: controls whatever player holds the active media session. */
@Composable
private fun ActivePlayerPanel(viewModel: CockpitViewModel) {
    val palette = LocalCentralisPalette.current
    val np by viewModel.nowPlaying.collectAsState()
    val env by viewModel.embeddedAppManager.envStatus.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(np.title, style = MaterialTheme.typography.headlineMedium, color = palette.textPrimary)
        Text(np.subtitle, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { viewModel.nowPlayingPrevious() }) { Text("Anterior", color = palette.textPrimary) }
            Button(
                onClick = { viewModel.nowPlayingTogglePlay() },
                colors = ButtonDefaults.buttonColors(containerColor = palette.accentCyan)
            ) { Text("Tocar / Pausar", color = palette.onAccent, fontWeight = FontWeight.Bold) }
            OutlinedButton(onClick = { viewModel.nowPlayingNext() }) { Text("Próxima", color = palette.textPrimary) }
        }
        if (!env.mediaListenerGranted) {
            OutlinedButton(onClick = { viewModel.adminManager.openNotificationListenerSettings() }) {
                Text("Permitir acesso a notificações para controlar o player", color = palette.accentAmber)
            }
        }
        OutlinedButton(onClick = { viewModel.selectTab(CockpitTab.SETTINGS) }) {
            Text("Escolher um app de música", color = palette.accentCyan)
        }
    }
}
