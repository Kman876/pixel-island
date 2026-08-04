package dev.kaif.island

import android.app.Notification
import android.app.PendingIntent
import android.service.notification.StatusBarNotification

/**
 * A call in progress, mirrored from whatever app is running it. We never own the
 * call, exactly as we never own the timer — so the island can't disagree with the
 * real thing, and cellular, WhatsApp, Telegram and Signal all work identically
 * because they all post a CATEGORY_CALL notification.
 */
data class CallInfo(
    val key: String,
    val pkg: String,
    val caller: CharSequence,
    /** Wall-clock ms the call connected; drives the count-up. */
    val startedAt: Long,
    val contentIntent: PendingIntent?,
) {
    fun elapsedMs(now: Long = System.currentTimeMillis()): Long =
        (now - startedAt).coerceAtLeast(0L)

    companion object {
        /** Notification.CallStyle, API 31+. 1 = incoming, 2 = ongoing, 3 = screening. */
        private const val EXTRA_CALL_TYPE = "android.callType"
        private const val CALL_TYPE_INCOMING = 1
        private const val CALL_TYPE_ONGOING = 2

        /**
         * Connected calls only. A ringing call is deliberately ignored: Android
         * fires the dialer's full-screen intent for those, and a full-screen
         * intent draws above every app overlay, so an island trying to own the
         * ring would be competing for pixels it cannot win.
         */
        @Suppress("DEPRECATION")
        private fun personName(extras: android.os.Bundle): CharSequence? =
            runCatching {
                extras.getParcelable<android.app.Person>("android.callPerson")?.name
            }.getOrNull()

        fun from(sbn: StatusBarNotification): CallInfo? {
            val n = sbn.notification
            if (n.category != Notification.CATEGORY_CALL) return null
            val extras = n.extras

            when (extras.getInt(EXTRA_CALL_TYPE, 0)) {
                CALL_TYPE_ONGOING -> Unit
                // Screening and incoming are both "not connected yet".
                CALL_TYPE_INCOMING -> return null
                else -> {
                    // Not a CallStyle notification — older WhatsApp builds post a
                    // plain ongoing one with no callType at all. A full-screen
                    // intent is what a ringing call has and a connected one
                    // doesn't, so it stands in for the missing extra.
                    if (n.fullScreenIntent != null) return null
                    if (n.flags and Notification.FLAG_ONGOING_EVENT == 0) return null
                }
            }

            // CallStyle carries the caller as a Person and does not always
            // populate EXTRA_TITLE. Falling through to null here would kill the
            // whole track silently, so the Person is checked too. Last resort is
            // the app's own label rather than giving up entirely — an unnamed
            // call is still worth showing.
            val caller = extras.getCharSequence(Notification.EXTRA_TITLE)
                ?: personName(extras)
                ?: extras.getCharSequence(Notification.EXTRA_TEXT)
                ?: "Call"

            return CallInfo(
                key = sbn.key,
                pkg = sbn.packageName,
                caller = caller,
                // Ongoing CallStyle notifications set `when` to the connect time
                // and setUsesChronometer(true), so it is already the anchor the
                // count-up needs — the same trick the sortKey timer path uses.
                startedAt = n.`when`.takeIf { it > 0 } ?: sbn.postTime,
                contentIntent = n.contentIntent,
            )
        }
    }
}
