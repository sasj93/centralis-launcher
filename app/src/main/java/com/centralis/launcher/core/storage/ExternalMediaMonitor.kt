package com.centralis.launcher.core.storage

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class ExternalVolume(val path: String, val label: String)

data class ExternalMediaState(
    val volumes: List<ExternalVolume> = emptyList(),
    val audio: List<File> = emptyList(),
    val video: List<File> = emptyList(),
    val scanning: Boolean = false,
    /** Goes up when a drive is plugged in while the app is running (not for one already there at start). */
    val mountSeq: Int = 0
)

/** USB drives / SD cards: what is plugged in and which music and videos they hold. */
@Singleton
class ExternalMediaMonitor @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(ExternalMediaState())
    val state: StateFlow<ExternalMediaState> = _state.asStateFlow()
    private var started = false
    private var scanJob: Job? = null

    fun start() {
        if (started) return
        started = true
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED); addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_EJECT); addAction(Intent.ACTION_MEDIA_REMOVED); addAction(Intent.ACTION_MEDIA_BAD_REMOVAL)
            addDataScheme("file")
        }
        runCatching {
            context.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) { refresh(plugged = i.action == Intent.ACTION_MEDIA_MOUNTED) }
            }, f)
        }
        refresh(plugged = false)
    }

    private fun volumes(): List<ExternalVolume> = runCatching {
        val sm = context.getSystemService(Context.STORAGE_SERVICE) as StorageManager
        sm.storageVolumes.filter { it.isRemovable && it.state == Environment.MEDIA_MOUNTED }.mapNotNull { v ->
            pathOf(v)?.let { ExternalVolume(it, v.getDescription(context) ?: "Pen drive") }
        }
    }.getOrDefault(emptyList())

    private fun pathOf(v: StorageVolume): String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) v.directory?.path
        else runCatching { StorageVolume::class.java.getMethod("getPath").invoke(v) as? String }.getOrNull()
            ?: v.uuid?.let { "/storage/$it" }

    fun refresh(plugged: Boolean) {
        scanJob?.cancel()
        scanJob = scope.launch {
            if (plugged) delay(1_200)                       // the mount settles a moment after the broadcast
            val vols = volumes()
            val before = _state.value.volumes.map { it.path }.toSet()
            val isNew = plugged && vols.any { it.path !in before }
            _state.update { it.copy(volumes = vols, scanning = vols.isNotEmpty(), audio = if (vols.isEmpty()) emptyList() else it.audio, video = if (vols.isEmpty()) emptyList() else it.video) }
            if (vols.isEmpty()) return@launch
            val audio = ArrayList<File>(); val video = ArrayList<File>()
            for (v in vols) scan(File(v.path), 0, audio, video)
            _state.update { it.copy(audio = audio, video = video, scanning = false, mountSeq = if (isNew) it.mountSeq + 1 else it.mountSeq) }
        }
    }

    private fun scan(dir: File, depth: Int, audio: MutableList<File>, video: MutableList<File>) {
        if (depth > MAX_DEPTH || audio.size + video.size >= MAX_FILES) return
        val list = dir.listFiles()?.sortedBy { it.name.lowercase() } ?: return
        for (f in list) {
            if (f.name.startsWith(".")) continue
            if (f.isDirectory) {
                if (depth == 0 && f.name in SKIP_ROOT) continue
                scan(f, depth + 1, audio, video)
            } else when (kindOf(f.name)) {
                FileKind.AUDIO -> audio += f
                FileKind.VIDEO -> video += f
                else -> {}
            }
            if (audio.size + video.size >= MAX_FILES) return
        }
    }

    companion object {
        private const val MAX_DEPTH = 6
        private const val MAX_FILES = 5_000
        private val SKIP_ROOT = setOf("Android", "System Volume Information", "LOST.DIR", "\$RECYCLE.BIN")
        private val AUDIO = setOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "wav", "wma")
        private val VIDEO = setOf("mp4", "mkv", "avi", "mov", "webm", "3gp", "m4v", "ts", "mpg", "mpeg")
        private val IMAGE = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")

        enum class FileKind { AUDIO, VIDEO, IMAGE, OTHER }

        fun kindOf(name: String): FileKind = when (name.substringAfterLast('.', "").lowercase()) {
            in AUDIO -> FileKind.AUDIO
            in VIDEO -> FileKind.VIDEO
            in IMAGE -> FileKind.IMAGE
            else -> FileKind.OTHER
        }
    }
}
