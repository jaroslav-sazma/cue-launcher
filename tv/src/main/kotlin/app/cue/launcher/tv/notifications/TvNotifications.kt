package app.cue.launcher.tv.notifications

import android.app.ActivityOptions
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.StateFlow
import kotlin.coroutines.cancellation.CancellationException

enum class OpenResult { Opened, NoAction, Failed }

@SingleIn(AppScope::class)
@Inject
class TvNotifications(private val context: Application) {

    val component = ComponentName(context, TvNotificationListener::class.java)

    internal val link = ShadeLink<NotificationListenerService>(AndroidListenerSystem(context, component))

    val shade: StateFlow<NotificationShade> get() = link.shade

    fun enter() = link.enter()

    fun leave() = link.leave()

    fun refresh() = link.refresh()

    fun accessRoute(): AccessRoute? = accessRouteOf { route ->
        val flags = PackageManager.ResolveInfoFlags.of(0)
        context.packageManager.resolveActivity(accessIntentOf(route, component), flags) != null
    }

    // Nothing a settings screen throws may reach the home screen.
    @Suppress("TooGenericExceptionCaught")
    fun openAccess(route: AccessRoute): Boolean = try {
        context.startActivity(accessIntentOf(route, component))
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: RuntimeException) {
        Log.w(TAG, "The notification access screen did not open (${failure.javaClass.simpleName})")
        false
    }

    // The notification's own intent, as the system's panel would send it. Trap: since Android 14 a
    // PendingIntent starts an activity with its creator's privileges only, and the app that posted it
    // is in the background; the launcher on screen lends its own by opting in. A notification that
    // cancels itself on a tap in the system's panel is cancelled here the same way.
    fun open(key: String): OpenResult {
        val sbn = posted(key)
        val intent = sbn?.notification?.contentIntent
        val result = when {
            sbn == null -> OpenResult.Failed
            intent == null -> OpenResult.NoAction
            send(intent) -> OpenResult.Opened
            else -> OpenResult.Failed
        }
        val autoCancel = sbn != null && sbn.notification.flags and Notification.FLAG_AUTO_CANCEL != 0 && sbn.isClearable
        if (result == OpenResult.Opened && autoCancel) dismiss(listOf(key))
        return result
    }

    // The system ignores a key that is no longer posted and one the user may not clear; what it does
    // cancel comes back through onNotificationRemoved.
    fun dismiss(keys: List<String>) {
        val service = link.service ?: return
        try {
            service.cancelNotifications(keys.toTypedArray())
        } catch (denied: SecurityException) {
            Log.w(TAG, "Notifications cannot be cancelled (${denied.javaClass.simpleName})")
        }
    }

    private fun posted(key: String): StatusBarNotification? {
        val service = link.service ?: return null
        return try {
            service.getActiveNotifications(arrayOf(key))?.firstOrNull()
        } catch (denied: SecurityException) {
            Log.w(TAG, "The notification cannot be read (${denied.javaClass.simpleName})")
            null
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun send(intent: PendingIntent): Boolean = try {
        intent.send(context, 0, null, null, null, null, lentStart())
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (gone: PendingIntent.CanceledException) {
        Log.w(TAG, "The notification's intent was cancelled (${gone.javaClass.simpleName})")
        false
    } catch (failure: RuntimeException) {
        Log.w(TAG, "The notification's intent did not start (${failure.javaClass.simpleName})")
        false
    }

    @Suppress("DEPRECATION") // its successors are API 36; on 34 and 35 this is the only opt-in
    private fun lentStart() = ActivityOptions.makeBasic()
        .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
        .toBundle()
}

private class AndroidListenerSystem(private val context: Context, private val component: ComponentName) :
    ListenerSystem {
    override fun granted(): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return manager.isNotificationListenerAccessGranted(component)
    }

    override fun rebind() {
        try {
            NotificationListenerService.requestRebind(component)
            Log.i(TAG, "Requesting a listener rebind")
        } catch (denied: SecurityException) {
            Log.w(TAG, "Rebind was denied (${denied.javaClass.simpleName})")
        }
    }

    override fun unbind() {
        try {
            NotificationListenerService.requestUnbind(component)
            Log.i(TAG, "Requesting a listener unbind")
        } catch (denied: SecurityException) {
            Log.w(TAG, "Unbind was denied (${denied.javaClass.simpleName})")
        }
    }
}
