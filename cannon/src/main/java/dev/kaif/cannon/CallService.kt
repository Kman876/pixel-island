package dev.kaif.cannon

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder

/**
 * Stands in for a dialer holding a live call.
 *
 * It has to be a foreground service: Android flatly refuses to post a CallStyle
 * notification otherwise —
 *
 *   IllegalArgumentException: Not posted. CallStyle notifications must be for a
 *   foreground service or user initated job or use a fullScreenIntent.
 *
 * A fullScreenIntent would have been the cheap way out, but that is exactly the
 * signal the island uses to recognise a RINGING call, so faking a connected one
 * that way would test the wrong path. Real dialers run an FGS; so does this.
 *
 * Started straight from the shell rather than via ShotReceiver, because a
 * background broadcast receiver may not start a foreground service on Android
 * 12+ (ForegroundServiceStartNotAllowedException) — adb has the privilege it
 * lacks:
 *
 *   adb shell am start-foreground-service -n dev.kaif.cannon/.CallService
 *   adb shell am stopservice -n dev.kaif.cannon/.CallService
 */
class CallService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * `--ez incoming true` posts a RINGING call instead of a connected one, to
     * prove the island ignores it.
     *
     * It is posted from this same foreground service rather than with a
     * fullScreenIntent, which was the obvious way and does not work: on Android
     * 14+ a fullScreenIntent is stripped at post time unless the app holds
     * USE_FULL_SCREEN_INTENT (not granted to anything but dialers and alarms),
     * leaving CallStyle with neither an FSI nor an FGS and the post rejected
     * outright. Coming from the FGS also tests the signal that actually matters —
     * android.callType — rather than the fallback heuristic.
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Cannon calls", NotificationManager.IMPORTANCE_LOW)
        )
        // Two minutes back, so the duration is immediately non-zero and visibly
        // advancing rather than sitting at 0:00 while you squint at it.
        val startedAt = System.currentTimeMillis() - 125_000L
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.sym_action_call)
            .setCategory(Notification.CATEGORY_CALL)
            .setOngoing(true)
            .setUsesChronometer(true)
            .setWhen(startedAt)
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0,
                    Intent(this, CannonActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            )
            .setStyle(
                if (intent?.getBooleanExtra("incoming", false) == true) {
                    Notification.CallStyle.forIncomingCall(
                        Person.Builder().setName("QA Caller").build(),
                        hangUp(this),
                        hangUp(this),
                    )
                } else {
                    Notification.CallStyle.forOngoingCall(
                        Person.Builder().setName("QA Caller").build(),
                        hangUp(this),
                    )
                }
            )
            .build()
        startForeground(ID, n)
        return START_NOT_STICKY
    }

    companion object {
        const val CHANNEL = "cannon_call"
        private const val ID = 900

        fun hangUp(context: Context): PendingIntent = PendingIntent.getBroadcast(
            context, 2,
            Intent(context, ReplyReceiver::class.java).putExtra("action", "hangup"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
