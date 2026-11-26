package pro.tngl.nisland.events

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import pro.tngl.nisland.domain.EventKind

class MediaEventProvider(context: Context) {
    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val component = ComponentName(context, NotificationEventProvider::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val controllers = linkedMapOf<MediaController, MediaController.Callback>()
    private val listener = MediaSessionManager.OnActiveSessionsChangedListener { bind(it.orEmpty()) }

    fun start() {
        runCatching {
            manager.addOnActiveSessionsChangedListener(listener, component, handler)
            bind(manager.getActiveSessions(component))
        }.onFailure { stop() }
    }

    fun stop() {
        manager.removeOnActiveSessionsChangedListener(listener)
        controllers.forEach { (controller, callback) -> controller.unregisterCallback(callback) }
        controllers.clear()
        IslandEventManager.remove("media")
    }

    private fun bind(sessions: List<MediaController>) {
        controllers.forEach { (controller, callback) -> controller.unregisterCallback(callback) }
        controllers.clear()
        sessions.forEach { controller ->
            val callback = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
                override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
                override fun onSessionDestroyed() {
                    controllers.remove(controller)?.let(controller::unregisterCallback)
                    publish()
                }
            }
            controllers[controller] = callback
            controller.registerCallback(callback, handler)
        }
        publish()
    }

    private fun publish() {
        val candidates = controllers.keys.filter { it.metadata != null }
        val controller = candidates.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: candidates.firstOrNull()
        val metadata = controller?.metadata
        if (controller == null || metadata == null) {
            IslandEventManager.remove("media")
            return
        }
        val state = controller.playbackState
        val playing = state?.state == PlaybackState.STATE_PLAYING
        val transport = controller.transportControls
        val actions = buildList {
            val supported = state?.actions ?: 0
            if (supported and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L)
                add(IslandAction("Prev") { runCatching { transport.skipToPrevious() } })
            val toggle = if (playing) PlaybackState.ACTION_PAUSE else PlaybackState.ACTION_PLAY
            if (supported and (toggle or PlaybackState.ACTION_PLAY_PAUSE) != 0L)
                add(IslandAction(if (playing) "Pause" else "Play") {
                    runCatching { if (playing) transport.pause() else transport.play() }
                })
            if (supported and PlaybackState.ACTION_SKIP_TO_NEXT != 0L)
                add(IslandAction("Next") { runCatching { transport.skipToNext() } })
        }
        IslandEventManager.publish(IslandEvent("media", EventKind.MEDIA,
            metadata.getString(MediaMetadata.METADATA_KEY_TITLE) ?: controller.packageName,
            metadata.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty(),
            bitmap = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART),
            playing = playing, position = state?.position?.coerceAtLeast(0) ?: 0,
            duration = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION),
            sampledAt = state?.lastPositionUpdateTime?.takeIf { it > 0 } ?: SystemClock.elapsedRealtime(),
            rate = if (playing) state?.playbackSpeed ?: 0f else 0f, actions = actions))
    }
}
