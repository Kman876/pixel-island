package dev.kaif.island

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState

data class MediaInfo(
    val title: String,
    val artist: String,
    val playing: Boolean,
    /** Source app, e.g. com.google.android.apps.youtube.music — drives the pill icon. */
    val packageName: String,
    val controller: MediaController,
)

/** Tracks the top active media session; notification-listener access unlocks it. */
class MediaWatcher(context: Context, private val onChange: (MediaInfo?) -> Unit) {
    private val msm = context.getSystemService(MediaSessionManager::class.java)
    private val component = ComponentName(context, NotifListener::class.java)
    private var controller: MediaController? = null
    private var watched: List<MediaController> = emptyList()

    private val cb = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = update()
        override fun onMetadataChanged(metadata: MediaMetadata?) = update()
        // Re-read the live list rather than dropping every watched session
        override fun onSessionDestroyed() {
            runCatching { pick(msm.getActiveSessions(component)) }
        }
    }
    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { pick(it ?: emptyList()) }

    fun start() {
        runCatching {
            msm.addOnActiveSessionsChangedListener(sessionsListener, component)
            pick(msm.getActiveSessions(component))
        }
    }

    fun stop() {
        runCatching { msm.removeOnActiveSessionsChangedListener(sessionsListener) }
        watched.forEach { runCatching { it.unregisterCallback(cb) } }
    }

    /**
     * Watch every session, but only ever surface one that is actually PLAYING.
     * A paused session left behind by another app used to pin the pill onscreen
     * forever, which is the "tacky permanent blob".
     */
    private fun pick(list: List<MediaController>) {
        watched.forEach { it.unregisterCallback(cb) }
        watched = list
        watched.forEach { it.registerCallback(cb) }
        update()
    }

    private fun update() {
        val c = watched.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        controller = c
        val md = c?.metadata
        if (c == null || md == null) { onChange(null); return }
        onChange(
            MediaInfo(
                title = md.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "♪",
                artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: "",
                playing = true,
                packageName = c.packageName,
                controller = c,
            )
        )
    }
}
