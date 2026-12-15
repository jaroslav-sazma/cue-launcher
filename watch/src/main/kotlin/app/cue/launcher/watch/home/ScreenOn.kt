package app.cue.launcher.watch.home

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect

// Whether the watch's screen is on, followed only while the screen is started. Trap: an app that
// targets Wear OS 6 or later stays started, and shown dimmed, when the watch goes ambient, and the
// system says so only as the screen going off; the app then asks the phone for nothing, and asks at
// once when it comes on.
@Composable
fun rememberScreenOn(): Boolean {
    val context = LocalContext.current
    var on by remember { mutableStateOf(true) }
    LifecycleStartEffect(context) {
        on = context.getSystemService(PowerManager::class.java)?.isInteractive != false
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                on = intent.action == Intent.ACTION_SCREEN_ON
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        onStopOrDispose { context.unregisterReceiver(receiver) }
    }
    return on
}
