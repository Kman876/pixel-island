package dev.kaif.island

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import rikka.shizuku.Shizuku

class SetupActivity : ComponentActivity() {

    private var overlayOk by mutableStateOf(false)
    private var listenerOk by mutableStateOf(false)
    private var iconsHidden by mutableStateOf(false)
    private var shizukuNote by mutableStateOf("")

    /**
     * Shizuku hands its permission result to a listener, not onActivityResult.
     * Re-applying from here rather than assuming success keeps the ✓ honest.
     */
    private val permListener =
        Shizuku.OnRequestPermissionResultListener { _, result ->
            if (result == PackageManager.PERMISSION_GRANTED) applyHide() else refreshShizuku()
        }

    private fun hideIcons() {
        when {
            StatusBarHider.needsPermission() -> runCatching { Shizuku.requestPermission(1) }
            StatusBarHider.available() -> applyHide()
            else -> shizukuNote = "Shizuku isn't running. Open the Shizuku app and start it, " +
                "then come back — the island re-applies this by itself once it appears."
        }
    }

    private fun applyHide() {
        iconsHidden = StatusBarHider.apply()
        refreshShizuku()
    }

    private fun refreshShizuku() {
        shizukuNote = when {
            iconsHidden ->
                "Icons hidden. This is lost on every reboot: restart Shizuku afterwards and " +
                    "the island re-applies it automatically."
            StatusBarHider.needsPermission() -> "Shizuku is running but hasn't granted access yet."
            StatusBarHider.available() -> "Shizuku ready."
            else -> "Optional. Without Shizuku the strip keeps its app icons."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { Shizuku.addRequestPermissionResultListener(permListener) }
        setContent {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Island setup", style = MaterialTheme.typography.headlineSmall)
                Step("1. Draw over other apps", overlayOk) {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName"),
                        )
                    )
                }
                Step("2. Notification access", listenerOk) {
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }
                // Optional: the island works fine without it, the strip is just
                // busier. Never gates "Start island" for that reason.
                Step("3. Hide notification icons (Shizuku)", iconsHidden) {
                    hideIcons()
                }
                Text(
                    text = shizukuNote,
                    style = MaterialTheme.typography.bodySmall,
                )
                Button(
                    onClick = {
                        startForegroundService(Intent(this@SetupActivity, IslandService::class.java))
                        finish()
                    },
                    enabled = overlayOk && listenerOk,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("4. Start island") }
            }
        }
    }

    override fun onDestroy() {
        runCatching { Shizuku.removeRequestPermissionResultListener(permListener) }
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        refreshShizuku()
        overlayOk = Settings.canDrawOverlays(this)
        listenerOk = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
            ?.contains(ComponentName(this, NotifListener::class.java).flattenToString()) == true
        // Auto-start once both grants exist, so relaunching after a reboot just works
        if (overlayOk && listenerOk) {
            startForegroundService(Intent(this, IslandService::class.java))
        }
    }
}

@androidx.compose.runtime.Composable
private fun Step(label: String, done: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = !done, modifier = Modifier.fillMaxWidth()) {
        Text(if (done) "$label ✓" else label)
    }
}
