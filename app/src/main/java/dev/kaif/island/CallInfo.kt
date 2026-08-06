package dev.kaif.island

import android.app.Notification
import android.app.PendingIntent
import android.service.notification.StatusBarNotification

/**
 * A call, mirrored from whatever app is running it. We never own the call,
 * exactly as we never own the timer — so the island can't disagree with the real
 * thing, and cellular, WhatsApp, Telegram and Signal all work identically because
 * they all post a CATEGORY_CALL notification.
 *
 * Answer and decline are the notification's OWN PendingIntents, fired as-is.
 * There is no telephony permission here and no second source of truth.
 */
data class CallInfo(
    val key: String,
    val pkg: String,
    val caller: CharSequence,
    /** Ringing, as opposed to connected. */
    val incoming: Boolean,
    /** Wall-clock ms the call connected; drives the count-up. Ringing: post time. */
    val startedAt: Long,
    val contentIntent: PendingIntent?,
    val answer: PendingIntent?,
    val decline: PendingIntent?,
    val hangUp: PendingIntent?,
) {
    fun elapsedMs(now: Long = System.currentTimeMillis()): Long =
        (now - startedAt).coerceAtLeast(0L)

    /** Nothing to offer without at least one of these — fall back to the app. */
    val actionable: Boolean get() = answer != null || decline != null

    companion object {
        /** Notification.CallStyle, API 31+. 1 = incoming, 2 = ongoing, 3 = screening. */
        private const val EXTRA_CALL_TYPE = "android.callType"
        private const val EXTRA_ANSWER_INTENT = "android.answerIntent"
        private const val EXTRA_DECLINE_INTENT = "android.declineIntent"
        private const val EXTRA_HANG_UP_INTENT = "android.hangUpIntent"
        private const val EXTRA_CALL_PERSON = "android.callPerson"
        private const val CALL_TYPE_INCOMING = 1
        private const val CALL_TYPE_ONGOING = 2
        private const val CALL_TYPE_SCREENING = 3

        private val ANSWER_WORDS = listOf("answer", "accept", "pick up")
        private val DECLINE_WORDS = listOf("decline", "reject", "ignore", "dismiss")

        @Suppress("DEPRECATION")
        private fun <T : android.os.Parcelable> parcelable(
            extras: android.os.Bundle,
            key: String,
        ): T? = runCatching { extras.getParcelable<T>(key) }.getOrNull()

        /**
         * Non-CallStyle apps put the same intents in plain actions instead, so the
         * button label is the only thing left to go on. Crude, but the alternative
         * is no answer button at all for those apps.
         */
        private fun actionMatching(n: Notification, words: List<String>): PendingIntent? =
            n.actions?.firstOrNull { a ->
                val t = a.title?.toString()?.lowercase() ?: return@firstOrNull false
                words.any { t.contains(it) }
            }?.actionIntent

        fun from(sbn: StatusBarNotification): CallInfo? {
            val n = sbn.notification
            if (n.category != Notification.CATEGORY_CALL) return null
            val extras = n.extras

            val incoming = when (extras.getInt(EXTRA_CALL_TYPE, 0)) {
                CALL_TYPE_ONGOING -> false
                CALL_TYPE_INCOMING, CALL_TYPE_SCREENING -> true
                else -> {
                    // Not a CallStyle notification — older WhatsApp builds post a
                    // plain one with no callType at all. A full-screen intent is
                    // what a ringing call has and a connected one doesn't, so it
                    // stands in for the missing extra.
                    if (n.fullScreenIntent == null &&
                        n.flags and Notification.FLAG_ONGOING_EVENT == 0
                    ) return null
                    n.fullScreenIntent != null
                }
            }

            // CallStyle carries the caller as a Person and does not always populate
            // EXTRA_TITLE. Falling through to null here would kill the whole track
            // silently, so the Person is checked too, and an unnamed call is still
            // worth showing rather than giving up.
            val caller = extras.getCharSequence(Notification.EXTRA_TITLE)
                ?: parcelable<android.app.Person>(extras, EXTRA_CALL_PERSON)?.name
                ?: extras.getCharSequence(Notification.EXTRA_TEXT)
                ?: "Call"

            return CallInfo(
                key = sbn.key,
                pkg = sbn.packageName,
                caller = caller,
                incoming = incoming,
                // Ongoing CallStyle notifications set `when` to the connect time
                // and setUsesChronometer(true), so it is already the anchor the
                // count-up needs — the same trick the sortKey timer path uses.
                startedAt = n.`when`.takeIf { it > 0 } ?: sbn.postTime,
                contentIntent = n.contentIntent,
                // Extras first: that is where CallStyle puts them verbatim. The
                // action-title match is only for apps that never used CallStyle.
                answer = parcelable(extras, EXTRA_ANSWER_INTENT)
                    ?: actionMatching(n, ANSWER_WORDS),
                decline = parcelable(extras, EXTRA_DECLINE_INTENT)
                    ?: actionMatching(n, DECLINE_WORDS),
                hangUp = parcelable(extras, EXTRA_HANG_UP_INTENT),
            )
        }
    }
}
