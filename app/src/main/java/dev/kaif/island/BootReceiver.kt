package dev.kaif.island

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Brings the island up after a reboot, so it is not dead until someone thinks to
 * open the app.
 *
 * Not the only path, deliberately. Android 15 restricted which foreground service
 * types may be started from BOOT_COMPLETED, and while `specialUse` is believed to
 * still be allowed, a silent refusal here would look exactly like the bug this is
 * meant to fix. NotifListener.onListenerConnected() starts the service too — the
 * system rebinds a notification listener by itself after boot — so if this is
 * denied the island still comes up as soon as anything is posted.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_LOCKED_BOOT_COMPLETED
        ) return
        Log.i(TAG, "boot: $action — starting island")
        runCatching {
            context.startForegroundService(Intent(context, IslandService::class.java))
        }.onFailure {
            // Almost certainly a background-FGS-launch refusal. Not fatal: the
            // listener path picks it up. Logged so the reboot test can tell which
            // route actually did the work.
            Log.w(TAG, "boot: start refused (${it.javaClass.simpleName}) — listener will retry")
        }
    }

    private companion object { const val TAG = "IslandBoot" }
}
