package app.cue.launcher.system

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.cue.launcher.system.watch.WatchTrigger

class NextAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED) return
        deliverAsync(context) { graph ->
            graph.alarmMonitor.onNextAlarm { nextAlarmMillis(context) }
            graph.watchMirror.publish(WatchTrigger.STEP)
        }
    }
}
