package dev.kaif.cannon

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Post a notification without ever coming to the foreground.
 *
 * The buttons in CannonActivity cannot test the case that matters most -- a
 * message arriving while ANOTHER app is in front holding the keyboard -- because
 * pressing a button makes the cannon itself the foreground app. Launching the
 * activity on a timer and finishing it doesn't work either: the process is killed
 * before the timer fires.
 *
 * A broadcast steals no focus and needs no process to already be alive:
 *
 *   adb shell am broadcast -n dev.kaif.cannon/.ShotReceiver --es shot reply
 *
 * Shots: reply (RemoteInput), bigtext, plain.
 */
class ShotReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        // Note: there is deliberately no "call" shot here. A connected call must
        // come from a foreground service (see CallService), and a background
        // broadcast receiver is not allowed to start one on Android 12+ —
        // ForegroundServiceStartNotAllowedException. adb has the privilege that
        // this receiver lacks, so CallService is started straight from the shell.
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(
                CannonActivity.CHANNEL, "Cannon", NotificationManager.IMPORTANCE_HIGH
            )
        )
        val b = Notification.Builder(context, CannonActivity.CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            // Real notifications carry one and tap-to-open is meaningless
            // without it -- openNotification() would just log "no contentIntent"
            // and the test would prove nothing.
            .setContentIntent(
                PendingIntent.getActivity(
                    context, 0,
                    Intent(context, CannonActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            )
        when (intent.getStringExtra("shot")) {
            // Should be IGNORED by the island: ringing belongs to the dialer's
            // full-screen intent, which outranks any overlay anyway. This one CAN
            // be posted from a receiver precisely because it has that intent.
            "call-ringing" -> b.setCategory(Notification.CATEGORY_CALL)
                .setOngoing(true)
                .setFullScreenIntent(CallService.hangUp(context), true)
                .setStyle(
                    Notification.CallStyle.forIncomingCall(
                        Person.Builder().setName("QA Caller").build(),
                        CallService.hangUp(context),
                        CallService.hangUp(context),
                    )
                )
            "reply" -> b.setContentTitle("Message from QA")
                .setContentText("Reply to me from the island")
                .addAction(replyAction(context))
            "bigtext" -> b.setContentTitle("BigText")
                .setContentText("Collapsed line")
                .setStyle(
                    Notification.BigTextStyle().bigText(
                        "This is the long-form body. It only fits in the island's " +
                            "EXPANDED card, so tapping the pill must reveal all of it."
                    )
                )
            else -> b.setContentTitle("Plain").setContentText("Short body")
        }
        nm.notify(NEXT_ID++, b.build())
    }

    private fun replyAction(context: Context): Notification.Action {
        val pi = PendingIntent.getBroadcast(
            context, 1,
            Intent(context, ReplyReceiver::class.java).putExtra("action", "reply"),
            // RemoteInput needs a mutable PendingIntent to carry the results back
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Action.Builder(null, "Reply", pi)
            .addRemoteInput(RemoteInput.Builder(ReplyReceiver.KEY_REPLY).setLabel("Reply").build())
            .build()
    }

    private companion object { var NEXT_ID = 500 }
}
