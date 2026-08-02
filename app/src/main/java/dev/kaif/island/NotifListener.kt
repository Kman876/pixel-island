package dev.kaif.island

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class NotifListener : NotificationListenerService() {

    /**
     * A listener only sees notifications posted AFTER it connects, so a timer
     * already running through a reboot, app update or service restart would be
     * invisible. Replay whatever is already in the shade on connect.
     */
    override fun onListenerConnected() {
        runCatching { activeNotifications }.getOrNull()?.forEach { sbn ->
            if (sbn.packageName == packageName) return@forEach
            TimerInfo.from(sbn, this)?.let { IslandBus.postTimer(it) }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        // Framework noise (ANR dialogs, "running in background", ranker groups)
        if (sbn.packageName == "android" || sbn.packageName == "com.android.systemui") return

        // Countdowns go to the timer track, never the transient peek queue —
        // otherwise every timer update would also fire a notification pill.
        TimerInfo.from(sbn, this)?.let { IslandBus.postTimer(it); return }

        IslandNotif.from(sbn)?.let { IslandBus.post(it) }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        IslandBus.timerRemoved(sbn.key)
        IslandBus.notifRemoved(sbn.key)
    }
}
