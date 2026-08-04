package dev.kaif.cannon

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Posts every notification shape the island must handle. */
class CannonActivity : ComponentActivity() {

    private val nm by lazy { getSystemService(NotificationManager::class.java) }
    private var id = 100

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
            .launch(Manifest.permission.POST_NOTIFICATIONS)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Cannon", NotificationManager.IMPORTANCE_HIGH)
        )

        // Scripted shots live in ShotReceiver, not here: they must not bring the
        // cannon to the foreground, and an activity always does.
        setContent {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Notification cannon", style = MaterialTheme.typography.headlineSmall)
                Shot("Plain") { it.setContentTitle("Plain").setContentText("Short body") }
                Shot("BigText") {
                    it.setContentTitle("BigText")
                        .setContentText("Collapsed line")
                        .setStyle(
                            Notification.BigTextStyle().bigText(
                                "This is the long-form body. It only fits in the island's " +
                                    "EXPANDED card, so tapping the pill must reveal all of it."
                            )
                        )
                }
                Shot("With actions") {
                    it.setContentTitle("Two actions").setContentText("Archive or snooze")
                        .addAction(action("Archive")).addAction(action("Snooze"))
                }
                Shot("RemoteInput reply") {
                    it.setContentTitle("Message from QA").setContentText("Reply to me from the island")
                        .addAction(replyAction())
                }
                Shot("Progress") {
                    it.setContentTitle("Downloading").setContentText("42%")
                        .setProgress(100, 42, false).setOngoing(true)
                }
                Shot("Ongoing") {
                    it.setContentTitle("Ongoing task").setContentText("Sticky, non-dismissable")
                        .setOngoing(true)
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun Shot(label: String, build: (Notification.Builder) -> Notification.Builder) {
        Button(
            onClick = {
                val b = Notification.Builder(this, CHANNEL)
                    .setSmallIcon(android.R.drawable.ic_dialog_email)
                nm.notify(id++, build(b).build())
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(label) }
    }

    private fun action(title: String): Notification.Action {
        val pi = PendingIntent.getBroadcast(
            this, title.hashCode(),
            Intent(this, ReplyReceiver::class.java).putExtra("action", title),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Action.Builder(null, title, pi).build()
    }

    private fun replyAction(): Notification.Action {
        val pi = PendingIntent.getBroadcast(
            this, 1,
            Intent(this, ReplyReceiver::class.java).putExtra("action", "reply"),
            // RemoteInput needs a mutable PendingIntent to carry the results back
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Action.Builder(null, "Reply", pi)
            .addRemoteInput(RemoteInput.Builder(ReplyReceiver.KEY_REPLY).setLabel("Reply").build())
            .build()
    }

    companion object { const val CHANNEL = "cannon" }
}
