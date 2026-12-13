package app.cue.launcher.system.watch

import android.app.Application
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.provider.CalendarContract
import android.util.Log
import androidx.core.content.edit
import app.cue.launcher.engine.WatchWake
import app.cue.launcher.system.bluetoothConnectGranted
import app.cue.launcher.system.calendarGranted
import app.cue.launcher.system.isGatedComponentEnabled
import app.cue.launcher.system.notifications.NotificationListenerLink
import app.cue.launcher.system.notifications.notificationListenerEnabled
import app.cue.launcher.system.setGatedComponentEnabled
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import java.util.Locale

// The wakes the watch alone needs, each switched on only while a watch with Cue: is connected and a
// watch scenario reads its state, and only with the permission its signal needs: without it the
// state reads as unknown on the phone too, so nothing would come of the wake. What is armed is kept
// on disk, as the receiver's setting and the listener's hold outlive the process; a calendar job
// does not outlive a reboot, which the next start of the home screen arms again.
@SingleIn(AppScope::class)
@Inject
class WatchWakes(
    private val application: Application,
    private val listener: NotificationListenerLink,
) : WatchWakeSwitches {

    private val preferences by lazy { wakePreferences(application) }

    override fun armed(): WatchArming {
        val wakes = preferences.getStringSet(KEY_ARMED, null).orEmpty()
            .mapNotNullTo(mutableSetOf()) { name -> WatchWake.entries.firstOrNull { it.name == name } }
        val devices = if (WatchWake.BLUETOOTH in wakes) storedDevices(preferences.all) else null
        return WatchArming(wakes, devices)
    }

    @Synchronized
    override fun arm(arming: WatchArming) {
        val allowedWakes = arming.wakes.filterTo(mutableSetOf(), ::allowed)
        val allowed = WatchArming(allowedWakes, arming.devices.takeIf { WatchWake.BLUETOOTH in allowedWakes })
        val before = armed()
        if (allowed == before) {
            if (WatchWake.CALENDAR in allowedWakes && !calendarJobPending(application)) {
                scheduleCalendarJob(application)
            }
            return
        }
        // The devices first: a receiver switched on before them would wake for any device.
        preferences.edit(commit = true) {
            val devices = allowed.devices
            if (devices == null) remove(KEY_DEVICES) else putStringSet(KEY_DEVICES, devices)
            putBoolean(KEY_ANY_DEVICE, devices == null)
            putStringSet(KEY_ARMED, allowedWakes.mapTo(mutableSetOf()) { it.name })
        }
        application.setGatedComponentEnabled(WatchBluetoothReceiver::class.java, WatchWake.BLUETOOTH in allowedWakes)
        listener.holdForWatch(WatchWake.DO_NOT_DISTURB in allowedWakes)
        if (WatchWake.CALENDAR in allowedWakes) scheduleCalendarJob(application) else cancelCalendarJob(application)
        val devices = when {
            WatchWake.BLUETOOTH !in allowedWakes -> ""
            allowed.devices == null -> ", any Bluetooth device"
            else -> ", ${allowed.devices.size} Bluetooth devices"
        }
        Log.i(WATCH_TAG, "Watch wakes armed: ${allowedWakes.sorted().ifEmpty { "none" }}$devices")
        (arming.wakes - allowedWakes).takeIf { it.isNotEmpty() }?.let {
            Log.i(WATCH_TAG, "Not armed without access: $it")
        }
    }

    // Everything off whatever the record says, for the watch's removal. The receiver goes off before
    // the record does: with no devices stored, a receiver still on would wake for any device.
    @Synchronized
    fun disarmAll() {
        application.setGatedComponentEnabled(WatchBluetoothReceiver::class.java, false)
        preferences.edit(commit = true) { clear() }
        listener.holdForWatch(false)
        cancelCalendarJob(application)
        Log.i(WATCH_TAG, "Watch wakes armed: none, the watch removed")
    }

    // A run of the calendar job leaves the next trigger under the same lock as the arming, so a wake
    // switched off meanwhile is not scheduled back; without READ_CALENDAR any more the wake is
    // switched off instead.
    @Synchronized
    fun rescheduleCalendarIfArmed() {
        val armed = armed()
        when (calendarRescheduleOf(armed.wakes, calendarGranted(application))) {
            CalendarReschedule.NONE -> Unit
            CalendarReschedule.SCHEDULE -> scheduleCalendarJob(application)
            CalendarReschedule.DISARM -> arm(armed.copy(wakes = armed.wakes - WatchWake.CALENDAR))
        }
    }

    private fun allowed(wake: WatchWake): Boolean = when (wake) {
        WatchWake.BLUETOOTH -> bluetoothConnectGranted(application)
        WatchWake.DO_NOT_DISTURB -> notificationListenerEnabled(application)
        WatchWake.CALENDAR -> calendarGranted(application)
    }
}

internal enum class CalendarReschedule { NONE, SCHEDULE, DISARM }

internal fun calendarRescheduleOf(armed: Set<WatchWake>, granted: Boolean): CalendarReschedule = when {
    WatchWake.CALENDAR !in armed -> CalendarReschedule.NONE
    granted -> CalendarReschedule.SCHEDULE
    else -> CalendarReschedule.DISARM
}

// Read by the receiver before anything of the graph is built: a broadcast for a device no watch
// scenario names — the watch's own reconnects among them — ends there.
internal fun watchBluetoothAdmits(context: Context, address: String?): Boolean =
    bluetoothAdmits(storedDevices(wakePreferences(context).all), address)

internal fun bluetoothAdmits(devices: Set<String>?, address: String?): Boolean =
    devices == null || (address != null && address.uppercase(Locale.ROOT) in devices)

// null is any device: stored so, or written by a build that kept no devices.
private fun storedDevices(stored: Map<String, *>): Set<String>? {
    if (stored[KEY_ANY_DEVICE] != false) return null
    return (stored[KEY_DEVICES] as? Set<*>).orEmpty().filterIsInstanceTo(mutableSetOf())
}

private fun wakePreferences(context: Context) =
    context.getSharedPreferences(WAKES_FILE, Context.MODE_PRIVATE)

private const val WAKES_FILE = "watch_wakes"
private const val KEY_ARMED = "armed"
private const val KEY_DEVICES = "devices"
private const val KEY_ANY_DEVICE = "any_device"

internal const val WATCH_TAG = "CueWatch"

private const val CALENDAR_JOB_ID = 0x0C0E_0001

// A content trigger fires once, so the job schedules itself again on each run; scheduling it while
// it is pending only replaces it.
internal fun scheduleCalendarJob(context: Context) {
    val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
    val calendar = JobInfo.TriggerContentUri(
        CalendarContract.CONTENT_URI,
        JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS,
    )
    val job = JobInfo.Builder(CALENDAR_JOB_ID, ComponentName(context, WatchCalendarJob::class.java))
        .addTriggerContentUri(calendar)
        .setTriggerContentUpdateDelay(CALENDAR_SETTLE_MILLIS)
        .setTriggerContentMaxDelay(CALENDAR_MAX_DELAY_MILLIS)
        .build()
    scheduler.schedule(job)
}

internal fun cancelCalendarJob(context: Context) {
    val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
    if (scheduler.getPendingJob(CALENDAR_JOB_ID) != null) scheduler.cancel(CALENDAR_JOB_ID)
}

internal fun calendarJobPending(context: Context): Boolean =
    context.getSystemService(JobScheduler::class.java)?.getPendingJob(CALENDAR_JOB_ID) != null

internal fun watchBluetoothReceiverEnabled(context: Context): Boolean =
    context.isGatedComponentEnabled(WatchBluetoothReceiver::class.java)

// A sync writes many rows at once; the job runs once they have settled.
private const val CALENDAR_SETTLE_MILLIS = 2_000L
private const val CALENDAR_MAX_DELAY_MILLIS = 30_000L
