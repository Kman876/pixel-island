package dev.kaif.island

import android.content.Intent
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log

class NotifListener : NotificationListenerService() {

    /**
     * A listener only sees notifications posted AFTER it connects, so a timer
     * already running through a reboot, app update or service restart would be
     * invisible. Replay whatever is already in the shade on connect.
     */
    override fun onListenerConnected() {
        // The system rebinds this listener on its own after a reboot, which makes
        // it a second, independent way to get the island running — worth having,
        // because a foreground-service start from BOOT_COMPLETED can be refused
        // by type on Android 15+ and BootReceiver would fail silently.
        // Idempotent: IslandService is START_STICKY and starting it twice is a no-op.
        runCatching {
            startForegroundService(Intent(this, IslandService::class.java))
        }.onFailure { Log.w("IslandBoot", "listener: start refused (${it.javaClass.simpleName})") }

        runCatching { activeNotifications }.getOrNull()?.forEach { sbn ->
            if (sbn.packageName == packageName) return@forEach
            CallInfo.from(sbn)?.let { IslandBus.postCall(it); return@forEach }
            TimerInfo.from(sbn, this)?.let { IslandBus.postTimer(it) }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        // Framework noise (ANR dialogs, "running in background", ranker groups)
        if (sbn.packageName == "android" || sbn.packageName == "com.android.systemui") return

        // A live call outranks everything, and like a countdown it is a state
        // rather than an event — so it must never reach the transient peek queue.
        CallInfo.from(sbn)?.let { IslandBus.postCall(it); return }

        // A call notification that produced no CallInfo is ringing or screening.
        // Return rather than falling through: otherwise it lands in the generic
        // peek queue and the island throws up a notification card next to the
        // dialer's own full-screen UI, which is the duplicate noise that keeping
        // out of ringing was meant to avoid.
        if (sbn.notification.category == android.app.Notification.CATEGORY_CALL) return

        // Countdowns go to the timer track, never the transient peek queue —
        // otherwise every timer update would also fire a notification pill.
        TimerInfo.from(sbn, this)?.let { IslandBus.postTimer(it); return }

        IslandNotif.from(sbn)?.let { IslandBus.post(it) }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        IslandBus.callRemoved(sbn.key)
        IslandBus.timerRemoved(sbn.key)
        IslandBus.notifRemoved(sbn.key)
    }
}
