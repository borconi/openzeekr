package com.openzeekr.app.ble

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.openzeekr.app.DepsHolder
import com.openzeekr.app.util.Logx
import com.openzeekr.core.R

/**
 * Handles the "Stop auto-lock" action on the walk-away "Car not locked" alert. After a walk-away lock
 * that didn't take (a door open), [ProximityController] watches for up to 5 min and re-locks once
 * everything is closed. That is wrong when you left someone at the car: they close the door and get
 * locked in, or the car chirps at repeated lock attempts. The action stops the watch for this walk-away
 * only; it never unlocks anything, and the next walk-away locks as normal.
 */
class RelockStopReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_STOP_RELOCK) return
        val proximity = (context.applicationContext as? DepsHolder)?.deps?.proximity
        if (proximity == null) {
            Logx.w("prox", "stop-relock tapped but no Deps - ignoring")
            return
        }
        val stopped = proximity.stopRelockWatch()
        Logx.d("prox", "stop-relock tapped -> ${if (stopped) "watch stopped" else "no watch running"}")
    }

    companion object {
        const val ACTION_STOP_RELOCK = "com.openzeekr.app.ble.STOP_RELOCK"

        /** Notification action that fires this receiver (explicit + immutable: only our app can trigger it). */
        fun action(ctx: Context): NotificationCompat.Action {
            val intent = Intent(ctx, RelockStopReceiver::class.java).setAction(ACTION_STOP_RELOCK)
            val pi = PendingIntent.getBroadcast(
                ctx, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            return NotificationCompat.Action.Builder(R.drawable.ic_logo, "Stop auto-lock", pi).build()
        }
    }
}
