package dev.kaif.cannon

import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast

/** Proves the island's inline reply round-trips: logs + toasts what came back. */
class ReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reply = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_REPLY)
        val action = intent.getStringExtra("action")
        val msg = if (reply != null) "REPLY RECEIVED: $reply" else "ACTION FIRED: $action"
        Log.i(TAG, msg)
        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
    }

    companion object {
        const val KEY_REPLY = "key_reply"
        const val TAG = "CannonReply"
    }
}
