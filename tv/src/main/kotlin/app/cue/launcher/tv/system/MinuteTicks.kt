package app.cue.launcher.tv.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.time.ZonedDateTime

// ACTION_TIME_TICK reaches only a receiver registered in code, and only while the flow is
// collected — collectAsStateWithLifecycle stops it with the activity and reads afresh on start.
internal fun minuteTicks(context: Context): Flow<ZonedDateTime> = callbackFlow {
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(received: Context?, intent: Intent?) {
            trySend(ZonedDateTime.now())
        }
    }
    context.registerReceiver(receiver, MINUTE_TICK_CHANGES, Context.RECEIVER_NOT_EXPORTED)
    send(ZonedDateTime.now())
    awaitClose { context.unregisterReceiver(receiver) }
}

private val MINUTE_TICK_CHANGES = IntentFilter().apply {
    addAction(Intent.ACTION_TIME_TICK)
    addAction(Intent.ACTION_TIME_CHANGED)
    addAction(Intent.ACTION_TIMEZONE_CHANGED)
}
