package dev.kaif.island

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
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

    /**
     * Sessions heard playing at least once, newest first. This is what separates
     * "music the user paused" from "an app that happens to own a media session" —
     * only the former earns the right to keep the island onscreen while paused.
     */
    private val played = ArrayDeque<MediaSession.Token>()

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
     * Watch every session, but only ever surface one that has been *played*.
     *
     * Not just "any paused session": one left behind by an app that was never
     * listened to used to pin the pill onscreen forever — the "tacky permanent
     * blob". Nor only PLAYING, which was the overcorrection: it made the island
     * vanish the instant you paused, taking its own transport controls with it.
     * Playing wins; else the newest session we heard play, if it is paused.
     * STOPPED/NONE/ERROR and destroyed sessions dismiss it — that is swipe-away.
     */
    private fun pick(list: List<MediaController>) {
        watched.forEach { it.unregisterCallback(cb) }
        watched = list
        watched.forEach { it.registerCallback(cb) }
        // A session that is gone must not be resurrectable, or swiping the app
        // away would leave a paused pill that nothing can dismiss.
        val live = list.map { it.sessionToken }.toSet()
        played.retainAll { it in live }
        update()
    }

    private fun update() {
        val playing = watched.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        }
        playing?.sessionToken?.let { t ->
            played.remove(t)
            played.addFirst(t)
        }
        // Fall back to the most recently played session if it is merely paused,
        // so pausing — including from the island's own button — doesn't take the
        // controls away with it.
        val c = playing ?: played.firstNotNullOfOrNull { t ->
            watched.firstOrNull {
                it.sessionToken == t && it.playbackState?.state == PlaybackState.STATE_PAUSED
            }
        }
        controller = c
        val md = c?.metadata
        if (c == null || md == null) { onChange(null); return }
        onChange(
            MediaInfo(
                title = md.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "♪",
                artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: "",
                playing = c.playbackState?.state == PlaybackState.STATE_PLAYING,
                packageName = c.packageName,
                controller = c,
            )
        )
    }
}
