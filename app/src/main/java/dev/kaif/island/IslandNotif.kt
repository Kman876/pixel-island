package dev.kaif.island

import android.app.Notification
import android.app.PendingIntent
import android.service.notification.StatusBarNotification

/** One notification, reduced to what the island renders and acts on. */
data class IslandNotif(
    val key: String,
    val pkg: String,
    val title: CharSequence,
    val text: CharSequence,
    val bigText: CharSequence,
    val contentIntent: PendingIntent?,
    /** Fallback art when the package has no launcher icon. */
    val smallIcon: android.graphics.drawable.Icon?,
    /** Original actions — kept so RemoteInput replies can fire the real PendingIntent. */
    val actions: List<Notification.Action>,
) {
    val replyAction: Notification.Action?
        get() = actions.firstOrNull { !it.remoteInputs.isNullOrEmpty() }

    companion object {
        fun from(sbn: StatusBarNotification): IslandNotif? {
            val n = sbn.notification
            if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return null
            val extras = n.extras
            val title = extras.getCharSequence(Notification.EXTRA_TITLE) ?: ""
            val text = extras.getCharSequence(Notification.EXTRA_TEXT) ?: ""
            if (title.isBlank() && text.isBlank()) return null
            return IslandNotif(
                key = sbn.key,
                pkg = sbn.packageName,
                title = title,
                text = text,
                bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: text,
                contentIntent = n.contentIntent,
                smallIcon = n.smallIcon,
                actions = n.actions?.toList() ?: emptyList(),
            )
        }
    }
}
