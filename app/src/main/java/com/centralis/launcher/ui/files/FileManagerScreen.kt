package com.centralis.launcher.ui.files

import android.os.Environment
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.centralis.launcher.core.storage.ExternalMediaMonitor
import com.centralis.launcher.core.storage.ExternalMediaMonitor.Companion.FileKind
import com.centralis.launcher.ui.CockpitViewModel
import com.centralis.launcher.ui.theme.LocalCentralisPalette
import com.centralis.launcher.ui.theme.onAccent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class Entry(val file: File, val isDir: Boolean, val kind: FileKind, val size: Long, val modified: Long)
private data class Clip(val file: File, val move: Boolean)

/**
 * Centralis' own file manager: internal storage and USB drives, big rows for the car. Music plays
 * in the built-in player (the whole folder, from the tapped track), videos and pictures open here.
 * Long-press a row for copy / move / delete.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileManagerScreen(viewModel: CockpitViewModel, onClose: () -> Unit) {
    val p = LocalCentralisPalette.current
    val scope = rememberCoroutineScope()
    val media by viewModel.externalMedia.state.collectAsState()
    var dir by remember { mutableStateOf<File?>(null) }
    var entries by remember { mutableStateOf<List<Entry>>(emptyList()) }
    var reload by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<File?>(null) }
    var clip by remember { mutableStateOf<Clip?>(null) }
    var confirmDelete by remember { mutableStateOf<File?>(null) }
    var status by remember { mutableStateOf("") }
    var video by remember { mutableStateOf<File?>(null) }
    var image by remember { mutableStateOf<File?>(null) }

    val roots = remember(media.volumes) {
        listOf(Triple(Environment.getExternalStorageDirectory(), "Armazenamento da central", Icons.Rounded.SdStorage)) +
            media.volumes.map { Triple(File(it.path), it.label, Icons.Rounded.Usb) }
    }
    fun isRoot(f: File?) = f != null && roots.any { it.first.path == f.path }

    LaunchedEffect(dir, reload) {
        val d = dir
        entries = if (d == null) emptyList() else withContext(Dispatchers.IO) {
            (d.listFiles() ?: emptyArray()).filter { !it.name.startsWith(".") }.map {
                Entry(it, it.isDirectory, if (it.isDirectory) FileKind.OTHER else ExternalMediaMonitor.kindOf(it.name), if (it.isDirectory) 0 else it.length(), it.lastModified())
            }.sortedWith(compareBy({ !it.isDir }, { it.file.name.lowercase() }))
        }
        selected = null
    }
    // A drive pulled out while we were inside it: back to the list of places.
    LaunchedEffect(media.volumes) { dir?.let { if (!it.exists()) dir = null } }

    fun up() { dir = dir?.let { if (isRoot(it)) null else it.parentFile } }
    BackHandler { when { video != null -> video = null; image != null -> image = null; dir != null -> up(); else -> onClose() } }

    // Swallows touches on empty areas: the tab underneath must not react.
    Box(Modifier.fillMaxSize().background(p.ground).clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { selected = null }) {
        Column(Modifier.fillMaxSize().padding(14.dp)) {
            // ---- header
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(p.surfaceElevated)
                        .clickable { if (dir == null) onClose() else up() },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Rounded.ArrowBack, contentDescription = "Voltar", tint = p.textPrimary, modifier = Modifier.size(28.dp)) }
                Column(Modifier.weight(1f)) {
                    Text("Arquivos", color = p.textPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text(
                        dir?.let { d -> roots.firstOrNull { d.path.startsWith(it.first.path) }?.let { r -> r.second + d.path.removePrefix(r.first.path) } ?: d.path }
                            ?: "Escolha onde procurar",
                        color = p.textSecondary, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                val c = clip
                val here = dir
                if (c != null && here != null) {
                    Chip(if (c.move) "Mover para cá" else "Colar aqui", primary = true) {
                        status = if (c.move) "Movendo…" else "Copiando…"
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                runCatching {
                                    val target = uniqueTarget(here, c.file.name)
                                    if (c.move && c.file.renameTo(target)) true
                                    else { c.file.copyRecursively(target); if (c.move) c.file.deleteRecursively(); true }
                                }.getOrDefault(false)
                            }
                            status = if (ok) "" else "Não deu para ${if (c.move) "mover" else "copiar"}"
                            clip = null; reload++
                        }
                    }
                    Chip("Cancelar") { clip = null }
                }
                Chip("Fechar") { onClose() }
            }
            Spacer(Modifier.height(12.dp))
            if (status.isNotBlank()) { Text(status, color = p.accentAmber, fontSize = 17.sp); Spacer(Modifier.height(6.dp)) }

            // ---- places
            if (dir == null) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    roots.forEach { (file, label, icon) ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.surfaceCard)
                                .clickable { dir = file }.padding(horizontal = 22.dp, vertical = 20.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(icon, contentDescription = null, tint = p.accentCyan, modifier = Modifier.size(36.dp))
                            Spacer(Modifier.width(18.dp))
                            Column(Modifier.weight(1f)) {
                                Text(label, color = p.textPrimary, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                                val free = runCatching { file.usableSpace }.getOrDefault(0L)
                                Text("${humanSize(free)} livres", color = p.textSecondary, fontSize = 16.sp)
                            }
                        }
                    }
                    if (media.volumes.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (media.scanning) Text("Procurando músicas e vídeos…", color = p.textSecondary, fontSize = 16.sp)
                        }
                    } else {
                        Text("Nenhum pen drive ou cartão conectado.", color = p.textMuted, fontSize = 17.sp)
                    }
                }
                return@Column
            }

            // ---- folder
            if (entries.isEmpty()) Text("Pasta vazia.", color = p.textMuted, fontSize = 18.sp)
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(entries, key = { it.file.path }) { e ->
                    val isSel = selected?.path == e.file.path
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (isSel) p.surfaceElevated else p.surfaceCard)
                            .combinedClickable(
                                onClick = {
                                    when {
                                        isSel -> selected = null
                                        e.isDir -> dir = e.file
                                        e.kind == FileKind.AUDIO -> {
                                            viewModel.radioEngine.deactivateHardwareAudio()
                                            video = e.file
                                        }
                                        e.kind == FileKind.VIDEO -> video = e.file
                                        e.kind == FileKind.IMAGE -> image = e.file
                                        else -> status = "A Centralis não abre esse tipo de arquivo"
                                    }
                                },
                                onLongClick = { selected = e.file }
                            )
                            .padding(horizontal = 18.dp, vertical = 13.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(iconFor(e), contentDescription = null, tint = if (e.isDir) p.accentCyan else p.textSecondary, modifier = Modifier.size(30.dp))
                            Spacer(Modifier.width(16.dp))
                            Text(e.file.name, color = p.textPrimary, fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(
                                if (e.isDir) DATE.format(Date(e.modified)) else humanSize(e.size),
                                color = p.textMuted, fontSize = 15.sp
                            )
                        }
                        if (isSel) {
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Chip("Copiar") { clip = Clip(e.file, move = false); selected = null }
                                Chip("Mover") { clip = Clip(e.file, move = true); selected = null }
                                Chip("Excluir", danger = true) { confirmDelete = e.file }
                            }
                        }
                    }
                }
            }
        }

        // ---- delete confirmation
        confirmDelete?.let { f ->
            Box(Modifier.fillMaxSize().background(Color(0xCC000000)).clickable { confirmDelete = null }, contentAlignment = Alignment.Center) {
                Column(Modifier.clip(RoundedCornerShape(22.dp)).background(p.surfaceCard).clickable { }.padding(26.dp)) {
                    Text("Excluir \"${f.name}\"?", color = p.textPrimary, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (f.isDirectory) "A pasta e tudo que está dentro dela serão apagados. Não dá para desfazer." else "Não dá para desfazer.", color = p.textSecondary, fontSize = 17.sp)
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Chip("Excluir", danger = true) {
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) { runCatching { f.deleteRecursively() }.getOrDefault(false) }
                                status = if (ok) "" else "Não deu para excluir"
                                confirmDelete = null; reload++
                            }
                        }
                        Chip("Manter") { confirmDelete = null }
                    }
                }
            }
        }

        // ---- viewers
        image?.let { f ->
            Box(Modifier.fillMaxSize().background(Color.Black).clickable { image = null }, contentAlignment = Alignment.Center) {
                AsyncImage(model = f, contentDescription = f.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            }
        }
        video?.let { f ->
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                AndroidView(
                    factory = { ctx ->
                        VideoView(ctx).apply {
                            setMediaController(MediaController(ctx).also { it.setAnchorView(this) })
                            setVideoPath(f.path)
                            setOnPreparedListener { start() }
                            setOnCompletionListener { video = null }
                            setOnErrorListener { _, _, _ -> status = "A central não tem decodificador para esse arquivo"; video = null; true }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
                Box(Modifier.align(Alignment.TopEnd).padding(14.dp)) { Chip("Fechar") { video = null } }
            }
        }
    }
}

private val DATE = SimpleDateFormat("dd/MM/yy", Locale("pt", "BR"))

private fun iconFor(e: Entry): ImageVector = when {
    e.isDir -> Icons.Rounded.Folder
    e.kind == FileKind.AUDIO -> Icons.Rounded.AudioFile
    e.kind == FileKind.VIDEO -> Icons.Rounded.Movie
    e.kind == FileKind.IMAGE -> Icons.Rounded.Image
    else -> Icons.Rounded.InsertDriveFile
}

internal fun humanSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format(Locale("pt", "BR"), "%.1f GB", bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> String.format(Locale("pt", "BR"), "%.1f MB", bytes / (1L shl 20).toDouble())
    bytes >= 1L shl 10 -> "${bytes shr 10} KB"
    else -> "$bytes B"
}

/** "foto.jpg" -> "foto (2).jpg" when the name is taken, so pasting never overwrites. */
internal fun uniqueTarget(dir: File, name: String): File {
    var t = File(dir, name)
    var n = 2
    val stem = name.substringBeforeLast('.', name)
    val ext = name.substringAfterLast('.', "").let { if (it.isEmpty() || !name.contains('.')) "" else ".$it" }
    while (t.exists()) { t = File(dir, "$stem ($n)$ext"); n++ }
    return t
}

@Composable
private fun Chip(label: String, primary: Boolean = false, danger: Boolean = false, onClick: () -> Unit) {
    val p = LocalCentralisPalette.current
    Box(
        Modifier.clip(RoundedCornerShape(16.dp))
            .background(when { primary -> p.accentCyan; danger -> p.accentCrimson.copy(alpha = 0.22f); else -> p.surfaceElevated })
            .clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        Text(label, color = when { primary -> p.onAccent; danger -> p.accentCrimson; else -> p.textPrimary }, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    }
}
