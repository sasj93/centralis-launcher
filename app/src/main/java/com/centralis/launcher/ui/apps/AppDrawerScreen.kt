package com.centralis.launcher.ui.apps

import androidx.compose.foundation.layout.width
import com.centralis.launcher.ui.theme.automotiveCarbonModifier
import com.centralis.launcher.ui.theme.CentralisSegmented
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.centralis.launcher.core.embed.AppCategoryFilter
import com.centralis.launcher.core.embed.AppSlotCategory
import com.centralis.launcher.core.embed.InstalledAppInfo
import com.centralis.launcher.ui.CockpitViewModel
import com.centralis.launcher.ui.theme.LocalCentralisPalette

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppDrawerScreen(viewModel: CockpitViewModel) {
    val palette = LocalCentralisPalette.current
    val apps by viewModel.embeddedAppManager.installedApps.collectAsState()
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(AppCategoryFilter.ALL) }
    var slotPickerTarget by remember { mutableStateOf<InstalledAppInfo?>(null) }

    val filteredApps = remember(apps, query, filter) {
        apps.filter { app ->
            val matchesFilter = filter == AppCategoryFilter.ALL || app.category == filter
            val matchesQuery = query.isBlank() ||
                app.label.contains(query, ignoreCase = true) ||
                app.packageName.contains(query, ignoreCase = true)
            matchesFilter && matchesQuery
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 14.dp, end = 14.dp, bottom = 14.dp, top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Buscar app (segure um app para fixar)") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp)
            )

            // Built-in tools that are not installed apps.
            val aux by viewModel.radioEngine.auxActive.collectAsState()
            DrawerTool("Arquivos") { viewModel.openFiles() }
            DrawerTool(if (aux) "AUX ligado" else "AUX", active = aux) { viewModel.radioEngine.setAux(!aux) }

            CentralisSegmented(
                labels = AppCategoryFilter.entries.map { it.label },
                selectedIndex = AppCategoryFilter.entries.indexOf(filter),
                onSelect = { filter = AppCategoryFilter.entries[it] },
                modifier = Modifier.width(380.dp),
                height = 56.dp
            )
        }

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 148.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f)
        ) {
            items(filteredApps, key = { it.packageName }) { app ->
                val iconBmp = remember(app.packageName) {
                    viewModel.embeddedAppManager.loadAppIcon(app.packageName)
                }
                Box(
                    modifier = Modifier
                        .height(124.dp)
                        .then(automotiveCarbonModifier(RoundedCornerShape(20.dp)))
                        .combinedClickable(
                            onClick = { viewModel.launchExternalPackage(app.packageName) },
                            onLongClick = { slotPickerTarget = app }
                        )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        if (iconBmp != null) {
                            Image(
                                bitmap = iconBmp,
                                contentDescription = app.label,
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(14.dp))
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Apps,
                                contentDescription = app.label,
                                tint = palette.accentCyan,
                                modifier = Modifier.size(44.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = app.label,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }

    slotPickerTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { slotPickerTarget = null },
            title = { Text("Definir ${target.label} como:") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppSlotCategory.entries.forEach { slot ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = palette.surfaceElevated,
                            border = BorderStroke(1.dp, palette.rimHairline),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.embeddedAppManager.assignSlot(slot, target.packageName)
                                    slotPickerTarget = null
                                }
                        ) {
                            Text(
                                text = "Slot de ${slot.label}",
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.textPrimary,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { slotPickerTarget = null }) { Text("Fechar") }
            }
        )
    }
}


@Composable
private fun DrawerTool(label: String, active: Boolean = false, onClick: () -> Unit) {
    val p = com.centralis.launcher.ui.theme.LocalCentralisPalette.current
    androidx.compose.foundation.layout.Box(
        modifier = Modifier
            .height(56.dp)
            .background(if (active) p.accentCyan else p.surfaceElevated, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (active) androidx.compose.ui.graphics.Color.Black else p.textPrimary,
            style = androidx.compose.material3.MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
    }
}
