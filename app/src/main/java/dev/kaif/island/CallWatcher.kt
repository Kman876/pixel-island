package dev.kaif.island

import android.content.Context
import android.media.AudioManager

/**
 * Says whether a call is actually CONNECTED, from the audio mode.
 *
 * The notification cannot answer this. Telegram's ringing notification is a
 * proper CATEGORY_CALL with answer/decline intents, but the moment it is
 * answered it posts a plain foreground-service notification —
 *
 *   channel=Other3  flags=ONGOING_EVENT|NO_CLEAR|FOREGROUND_SERVICE
 *
 * with no category, no android.callType and no intents. Nothing there marks it as
 * a call, so the island treated a live call as an ordinary notification and
 * peeked it. Assuming apps re-post with callType=2 once answered was simply
 * wrong.
 *
 * The audio mode is true for every call there is: MODE_IN_CALL for cellular,
 * MODE_IN_COMMUNICATION for VoIP. It needs no permission and no per-app
 * knowledge, which is the same reason the media track watches sessions rather
 * than trying to recognise music apps.
 */
class CallWatcher(context: Context, private val onChange: (Boolean) -> Unit) {

    private val am = context.getSystemService(AudioManager::class.java)

    private val listener = AudioManager.OnModeChangedListener { mode -> emit(mode) }

    private var last: Boolean? = null

    fun start() {
        runCatching {
            am.addOnModeChangedListener(context_executor, listener)
            emit(am.mode)
        }
    }

    fun stop() {
        runCatching { am.removeOnModeChangedListener(listener) }
    }

    private fun emit(mode: Int) {
        // RINGTONE is deliberately not "connected": the phone is still ringing,
        // and that state belongs to the incoming card, not the duration pill.
        val connected = mode == AudioManager.MODE_IN_CALL ||
            mode == AudioManager.MODE_IN_COMMUNICATION
        if (connected == last) return
        last = connected
        onChange(connected)
    }

    private val context_executor = java.util.concurrent.Executor { it.run() }
}
