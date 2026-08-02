package dev.kaif.island

import android.app.Notification
import android.app.NotificationManager
import android.os.Bundle
import android.provider.Settings
import android.service.notification.Adjustment
import android.service.notification.NotificationAssistantService
import android.service.notification.StatusBarNotification
import android.util.Log

/**
 * Makes the island *replace* the system heads-up banner instead of duplicating it.
 *
 * A NotificationListenerService can only observe — it cannot stop a banner.
 * onNotificationEnqueued runs before the notification is posted, so lowering
 * importance to IMPORTANCE_LOW here suppresses the heads-up while leaving the
 * entry intact in the shade. Nothing is cancelled: miss the peek and the
 * notification is still waiting for you.
 *
 * NotificationAssistantService is @SystemApi — see the :stubs module. Enable with:
 *   adb shell cmd notification allow_assistant dev.kaif.island/.IslandAssistant
 */
class IslandAssistant : NotificationAssistantService() {

    override fun onNotificationEnqueued(sbn: StatusBarNotification): Adjustment? {
        if (!suppressEnabled()) return null
        if (sbn.packageName == packageName) return null

        val n = sbn.notification
        // Ongoing/foreground-service notices never produce a heads-up anyway,
        // and demoting them can affect service priority.
        if (n.flags and Notification.FLAG_ONGOING_EVENT != 0) return null
        if (n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0) return null

        Log.i(TAG, "suppressing HUN for ${sbn.packageName}")
        return Adjustment(
            sbn.packageName,
            sbn.key,
            Bundle().apply {
                putInt(Adjustment.KEY_IMPORTANCE, NotificationManager.IMPORTANCE_LOW)
            },
            "island replaces the heads-up",
            sbn.user,
        )
    }

    /** Runtime switch so behaviour can be A/B'd without reinstalling. */
    private fun suppressEnabled(): Boolean =
        Settings.Global.getString(contentResolver, "island_suppress_hun") != "0"

    override fun onNotificationPosted(sbn: StatusBarNotification?) = Unit
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = Unit

    companion object { private const val TAG = "IslandAssistant" }
}
