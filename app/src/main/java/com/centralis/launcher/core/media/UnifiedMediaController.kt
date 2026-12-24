package com.centralis.launcher.core.media

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import android.view.KeyEvent
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

class CentralisMediaListenerService : NotificationListenerService() {
    override fun onListenerConnected() {
        super.onListenerConnected()
        ExternalMediaSessionBridge.notifyListenerConnected(this)
    }
}

data class ExternalMediaSnapshot(
    val packageName: String = "",
    val title: String = "",
    val artist: String = "",
    val isPlaying: Boolean = false,
    val artwork: Bitmap? = null
)

object ExternalMediaSessionBridge {
    private val _externalState = MutableStateFlow<ExternalMediaSnapshot?>(null)
    val externalState: StateFlow<ExternalMediaSnapshot?> = _externalState.asStateFlow()

    private var activeController: MediaController? = null

    fun notifyListenerConnected(context: Context) {
        runCatching {
            val msm = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
            val comp = ComponentName(context, CentralisMediaListenerService::class.java)
            updateControllers(context, msm.getActiveSessions(comp))
            msm.addOnActiveSessionsChangedListener({ list ->
                updateControllers(context, list.orEmpty())
            }, comp)
        }
    }

    private fun updateControllers(context: Context, controllers: List<MediaController>) {
        val external = controllers.firstOrNull { it.packageName != context.packageName }
        activeController = external
        if (external == null) {
            _externalState.value = null
            return
        }
        publishController(external)
        external.registerCallback(object : MediaController.Callback() {
            override fun onPlaybackStateChanged(state: PlaybackState?) = publishController(external)
            override fun onMetadataChanged(metadata: MediaMetadata?) = publishController(external)
        })
    }

    private fun publishController(controller: MediaController) {
        val meta = controller.metadata
        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: ""
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: ""
        val playing = controller.playbackState?.state == PlaybackState.STATE_PLAYING
        val art = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        if (title.isBlank() && !playing) {
            _externalState.value = null
        } else {
            _externalState.value = ExternalMediaSnapshot(
                packageName = controller.packageName,
                title = title,
                artist = artist,
                isPlaying = playing,
                artwork = art?.let { Bitmap.createScaledBitmap(it, 128, 128, true) }
            )
        }
    }

    fun togglePlayPause() {
        val ctrl = activeController ?: return
        val playing = ctrl.playbackState?.state == PlaybackState.STATE_PLAYING
        if (playing) ctrl.transportControls.pause() else ctrl.transportControls.play()
    }

    fun skipNext() {
        activeController?.transportControls?.skipToNext()
    }

    fun skipPrevious() {
        activeController?.transportControls?.skipToPrevious()
    }
}

enum class MediaSourceKind { EXTERNAL, NONE }

data class UnifiedMediaState(
    val source: MediaSourceKind = MediaSourceKind.NONE,
    val title: String = "Nenhuma faixa tocando",
    val artist: String = "Toque para escolher um player",
    val artworkUrl: String? = null,
    val externalArtwork: Bitmap? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val progressPercent: Int = 0,
    /** Package of the external media session (e.g. com.tw.bt for phone Bluetooth audio). */
    val externalPackage: String = ""
)

@Singleton
class UnifiedMediaController @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _mediaState = MutableStateFlow(UnifiedMediaState())
    val mediaState: StateFlow<UnifiedMediaState> = _mediaState.asStateFlow()

    init {
        scope.launch {
            ExternalMediaSessionBridge.externalState.collect { ext -> update(ext) }
        }
    }

    private fun update(ext: ExternalMediaSnapshot?) {
        _mediaState.value = if (ext == null) {
            UnifiedMediaState()
        } else {
            UnifiedMediaState(
                source = MediaSourceKind.EXTERNAL,
                title = ext.title.ifBlank { ext.packageName },
                artist = ext.artist.ifBlank { "App Externo" },
                externalArtwork = ext.artwork,
                isPlaying = ext.isPlaying,
                progressPercent = 0,
                externalPackage = ext.packageName
            )
        }
    }

    fun togglePlayPause() = ExternalMediaSessionBridge.togglePlayPause()

    fun nextTrack() = ExternalMediaSessionBridge.skipNext()

    fun previousTrack() = ExternalMediaSessionBridge.skipPrevious()

    fun handleSteeringWheelKey(keyCode: Int): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                togglePlayPause()
                true
            }
            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                nextTrack()
                true
            }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                previousTrack()
                true
            }
            else -> false
        }
    }
}
