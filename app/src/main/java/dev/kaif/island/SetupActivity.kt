package dev.kaif.island

import android.content.ComponentName
import android.content.Intent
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

class SetupActivity : ComponentActivity() {

    private var overlayOk by mutableStateOf(false)
    private var listenerOk by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
                Button(
                    onClick = {
                        startForegroundService(Intent(this@SetupActivity, IslandService::class.java))
                        finish()
                    },
                    enabled = overlayOk && listenerOk,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("3. Start island") }
            }
        }
    }

    override fun onResume() {
        super.onResume()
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
