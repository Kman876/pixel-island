package dev.kaif.island

import android.content.pm.PackageManager
import android.util.Log
import rikka.shizuku.Shizuku

/**
 * Hides the status bar's notification icons so the island has the strip to
 * itself, using Shizuku's shell privilege.
 *
 * Why it takes this much machinery: the notification icon area is NOT one of the
 * `Settings.Secure.icon_blacklist` slots — that list only covers what
 * `cmd statusbar get-status-icons` prints (wifi, bluetooth, alarm_clock…). The
 * only reach into it is `DISABLE_NOTIFICATION_ICONS`, which needs
 * `android.permission.STATUS_BAR`. That is signature-level, and `pm grant` only
 * handles runtime permissions, so a sideloaded app can never hold it. Shizuku
 * runs the command as shell instead, which can.
 *
 * Only `notification-icons` is sent. The clock, wifi, signal and battery stay:
 * the charge pill spans the strip with its content centred specifically so those
 * land on its free ends and appear to sit inside the lozenge.
 *
 * **The flag does not survive a reboot** and can be lost at any time — it is held
 * against a binder token, not persisted. Nothing here changes that. On an
 * unrooted phone Shizuku itself must also be restarted after each boot, which is
 * why IslandService re-applies on `addBinderReceivedListener`: the routine
 * becomes "open Shizuku", with no cable and nothing else to remember.
 */
object StatusBarHider {

    private const val TAG = "IslandStatusBar"
    private const val DISABLE_NOTIFICATION_ICONS = 0x00020000

    /** Shizuku running AND permission granted — both, or the call just throws. */
    fun available(): Boolean = runCatching {
        Shizuku.pingBinder() &&
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    /** True when Shizuku is up but has not been granted to us yet. */
    fun needsPermission(): Boolean = runCatching {
        Shizuku.pingBinder() &&
            Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    fun apply(): Boolean = send("notification-icons")

    fun revert(): Boolean = send("none")

    private fun send(flag: String): Boolean {
        if (!available()) {
            Log.i(TAG, "skip: Shizuku unavailable or not granted")
            return false
        }
        val ok = exec("cmd statusbar send-disable-flag $flag")
        if (!ok) { Log.w(TAG, "send failed for '$flag'"); return false }

        // Read it back. The command exits 0 whether or not the flag sticks --
        // that is how the icons once came back with no reboot and no error, so
        // trusting the send is exactly the mistake to avoid here.
        val landed = disabledFlags()?.let { (it and DISABLE_NOTIFICATION_ICONS) != 0 }
        val want = flag != "none"
        return when {
            landed == null -> { Log.w(TAG, "sent '$flag' but could not verify"); true }
            landed == want -> { Log.i(TAG, "'$flag' verified (mDisabled1 checked)"); true }
            else -> { Log.w(TAG, "'$flag' did NOT stick"); false }
        }
    }

    private fun disabledFlags(): Int? {
        val out = capture("dumpsys statusbar") ?: return null
        val m = Regex("""mDisabled1=0x([0-9a-fA-F]+)""").find(out) ?: return null
        return m.groupValues[1].toIntOrNull(16)
    }

    /**
     * Shizuku.newProcess is @hide, so it is only reachable by reflection. Every
     * call is wrapped: a Shizuku that died between the ping and here must leave
     * the icons visible, never take the island down with it.
     */
    private fun newProcess(cmd: Array<String>): Process? = runCatching {
        val m = Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java
        ).apply { isAccessible = true }
        m.invoke(null, cmd, null, null) as Process
    }.onFailure { Log.w(TAG, "newProcess: ${it.javaClass.simpleName}") }.getOrNull()

    private fun exec(command: String): Boolean = runCatching {
        val p = newProcess(arrayOf("sh", "-c", command)) ?: return false
        p.waitFor() == 0
    }.getOrDefault(false)

    private fun capture(command: String): String? = runCatching {
        val p = newProcess(arrayOf("sh", "-c", command)) ?: return null
        val text = p.inputStream.bufferedReader().use { it.readText() }
        p.waitFor()
        text
    }.getOrNull()
}
