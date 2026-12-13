package app.cue.launcher.watch

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.wear.compose.material3.TimeSource
import androidx.wear.compose.material3.TimeTextDefaults

// Wear's own time source keeps its clock receiver for as long as the composition lives, and a
// stopped activity keeps its composition; this one listens only while the screen is started, and
// reads the clock afresh when it starts again.
internal object StartedTimeSource : TimeSource {

    @Composable
    override fun currentTime(): String {
        val context = LocalContext.current
        val format = TimeTextDefaults.timeFormat()
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LifecycleStartEffect(context) {
            now = System.currentTimeMillis()
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    now = System.currentTimeMillis()
                }
            }
            context.registerReceiver(receiver, clockChanges(), Context.RECEIVER_NOT_EXPORTED)
            onStopOrDispose { context.unregisterReceiver(receiver) }
        }
        return DateFormat.format(format, now).toString()
    }

    private fun clockChanges() = IntentFilter().apply {
        addAction(Intent.ACTION_TIME_TICK)
        addAction(Intent.ACTION_TIME_CHANGED)
        addAction(Intent.ACTION_TIMEZONE_CHANGED)
    }
}
