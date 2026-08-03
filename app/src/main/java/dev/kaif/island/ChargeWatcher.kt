package dev.kaif.island

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

data class ChargeInfo(val percent: Int)

/**
 * Fires when the charger goes in. Deliberately only that: unplug, full and low
 * battery were all considered and left out.
 *
 * This is a *transient* source — it announces an event rather than tracking a
 * state, so the service peeks it and then falls back. Nothing here holds the
 * island open.
 */
class ChargeWatcher(private val context: Context, private val onPlugged: (ChargeInfo) -> Unit) {

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            if (intent.action != Intent.ACTION_POWER_CONNECTED) return
            onPlugged(ChargeInfo(percent()))
        }
    }

    fun start() {
        runCatching {
            context.registerReceiver(receiver, IntentFilter(Intent.ACTION_POWER_CONNECTED))
        }
    }

    fun stop() {
        runCatching { context.unregisterReceiver(receiver) }
    }

    /**
     * Read the level from the sticky ACTION_BATTERY_CHANGED broadcast rather
     * than subscribing to it: it fires constantly, and the pill only needs the
     * number at the moment the cable went in.
     */
    fun percent(): Int {
        val b = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull() ?: return 0
        val level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        return if (level < 0 || scale <= 0) 0 else (level * 100) / scale
    }
}
