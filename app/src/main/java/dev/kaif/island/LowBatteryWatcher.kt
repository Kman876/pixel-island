package dev.kaif.island

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

data class LowBatteryInfo(val percent: Int)

/**
 * Announces the battery falling through a threshold on its way down.
 *
 * The counterpart to [ChargeWatcher], and transient in exactly the same way: it
 * reports an event rather than tracking a state, so the service peeks it and then
 * falls back. Nothing here holds the island open.
 *
 * Unlike [ChargeWatcher] this has to *subscribe* to ACTION_BATTERY_CHANGED rather
 * than read it stickily, because the interesting moment is a crossing and only a
 * stream shows one. That broadcast fires constantly, so everything below is about
 * calling back as rarely as possible.
 */
class LowBatteryWatcher(
    private val context: Context,
    private val onLow: (LowBatteryInfo) -> Unit,
) {

    /**
     * 20% is the warning, 10% is the "now really" — iOS's two-step, and far enough
     * apart that the second one lands as new information rather than nagging.
     */
    private val thresholds = intArrayOf(20, 10)

    /**
     * Which thresholds have already spoken. Without this the alert re-fires on
     * every broadcast for as long as the level sits on 20, which on a phone that
     * discharges slowly is minutes of it.
     */
    private val fired = mutableSetOf<Int>()

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            if (intent.action != Intent.ACTION_BATTERY_CHANGED) return

            // Plugged in, "low" is not news — the level is on its way back up and
            // Track.CHARGE owns the strip anyway. Reset here too, so unplugging a
            // topped-up phone can warn again later in the day.
            if (intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0) {
                fired.clear()
                return
            }

            val level = percentOf(intent) ?: return

            // Back above the first threshold: rearm everything.
            if (level > thresholds.max()) {
                fired.clear()
                return
            }

            // The lowest threshold this level has fallen to, and only if it hasn't
            // already been announced. Crossing 20 -> 19 must stay silent.
            val crossed = thresholds.filter { level <= it }.minOrNull() ?: return
            if (!fired.add(crossed)) return
            onLow(LowBatteryInfo(level))
        }
    }

    fun start() {
        runCatching {
            context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }
    }

    fun stop() {
        runCatching { context.unregisterReceiver(receiver) }
    }

    private fun percentOf(intent: Intent): Int? {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        return if (level < 0 || scale <= 0) null else (level * 100) / scale
    }
}
