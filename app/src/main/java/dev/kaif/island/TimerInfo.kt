package dev.kaif.island

import android.app.Notification
import android.service.notification.StatusBarNotification
import android.widget.Chronometer
import android.widget.FrameLayout
import android.content.Context
import android.view.ViewGroup

/** A countdown mirrored from a clock app. We never own the timer. */
data class TimerInfo(
    val pkg: String,
    val key: String,
    /** Wall-clock ms when the timer fires. Meaningless while paused. */
    val endAt: Long,
    /** Frozen remaining ms; only meaningful while paused. */
    val pausedRemaining: Long,
    val paused: Boolean,
    val expired: Boolean,
    val actions: List<Notification.Action>,
) {
    fun remainingMs(now: Long = System.currentTimeMillis()): Long =
        if (paused) pausedRemaining else (endAt - now).coerceAtLeast(0L)

    companion object {
        // Google Clock puts a debug string in sortKey and leaves title/text null:
        //   "1 8|↺354|RUNNING|▶16:22:27.400|Σ0:02:30|Δ0:00:03|⏳0:02:27"
        // ⏳ is remaining AT POST TIME, anchored by notification.when, so we can
        // count down locally without the app re-posting. Undocumented and
        // Clock-specific — hence the Chronometer fallback below.
        private val STATE = Regex("""\|(RUNNING|PAUSED|EXPIRED)\|""")
        private val REMAINING = Regex("""⏳(\d+):(\d{2}):(\d{2})""")

        fun from(sbn: StatusBarNotification, context: Context): TimerInfo? =
            fromSortKey(sbn) ?: fromChronometer(sbn, context)

        private fun fromSortKey(sbn: StatusBarNotification): TimerInfo? {
            val sortKey = sbn.notification.sortKey ?: return null
            val state = STATE.find(sortKey)?.groupValues?.get(1) ?: return null
            val m = REMAINING.find(sortKey) ?: return null
            val (h, mi, s) = m.destructured
            val remainingAtPost = (h.toLong() * 3600 + mi.toLong() * 60 + s.toLong()) * 1000
            val postedAt = sbn.notification.`when`.takeIf { it > 0 } ?: sbn.postTime
            return TimerInfo(
                pkg = sbn.packageName,
                key = sbn.key,
                endAt = postedAt + remainingAtPost,
                pausedRemaining = remainingAtPost,
                paused = state == "PAUSED",
                expired = state == "EXPIRED",
                actions = sbn.notification.actions?.toList() ?: emptyList(),
            )
        }

        /**
         * Generic path for clock apps that embed a counting-down Chronometer in a
         * custom notification layout. Reads the widget's own base time rather
         * than any text, so it stays accurate between posts.
         */
        private fun fromChronometer(sbn: StatusBarNotification, context: Context): TimerInfo? {
            val views = sbn.notification.contentView ?: return null
            val chrono = runCatching {
                val host = FrameLayout(context)
                val inflated = views.apply(context, host)
                findChronometer(inflated as? ViewGroup ?: return null)
            }.getOrNull() ?: return null
            if (!chrono.isCountDown) return null
            val remaining = chrono.base - android.os.SystemClock.elapsedRealtime()
            if (remaining <= 0) return null
            return TimerInfo(
                pkg = sbn.packageName,
                key = sbn.key,
                endAt = System.currentTimeMillis() + remaining,
                pausedRemaining = remaining,
                paused = false,
                expired = false,
                actions = sbn.notification.actions?.toList() ?: emptyList(),
            )
        }

        private fun findChronometer(group: ViewGroup): Chronometer? {
            for (i in 0 until group.childCount) {
                when (val child = group.getChildAt(i)) {
                    is Chronometer -> return child
                    is ViewGroup -> findChronometer(child)?.let { return it }
                }
            }
            return null
        }
    }
}
