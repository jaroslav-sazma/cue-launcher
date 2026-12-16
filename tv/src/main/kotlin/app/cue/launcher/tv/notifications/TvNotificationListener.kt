package app.cue.launcher.tv.notifications

import android.app.Notification
import android.content.pm.ApplicationInfo
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import app.cue.launcher.tv.TvApplication

// Everything it hears goes to TvNotifications, which decides whether it is wanted at all.
class TvNotificationListener : NotificationListenerService() {

    private val notifications: TvNotifications?
        get() = (applicationContext as? TvApplication)?.graph?.notifications

    override fun onListenerConnected() {
        super.onListenerConnected()
        notifications?.link?.onConnected(this) { activeOrNull()?.mapNotNull(::tvNotificationOrNull) }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        notifications?.link?.onDisconnected(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val link = notifications?.link
        if (sbn == null || link == null || !link.hears(this)) return
        tvNotificationOrNull(sbn)?.let { link.onPosted(this, it) }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        sbn ?: return
        notifications?.link?.onRemoved(this, sbn.key)
    }

    // null when the posted notifications cannot be read — access revoked meanwhile — which is not
    // the same as nothing posted.
    private fun activeOrNull(): List<StatusBarNotification>? = try {
        activeNotifications?.toList()
    } catch (denied: SecurityException) {
        Log.w(TAG, "Posted notifications cannot be read (${denied.javaClass.simpleName})")
        null
    }
}

// Another app's extras may hold anything, a class this process cannot unparcel included; such a
// notification is left out rather than taking the launcher down.
@Suppress("TooGenericExceptionCaught")
internal fun tvNotificationOrNull(sbn: StatusBarNotification): TvNotification? = try {
    val notification = sbn.notification
    val extras = notification.extras
    TvNotification(
        key = sbn.key,
        packageName = sbn.packageName,
        title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
        text = (extras.getCharSequence(Notification.EXTRA_TEXT) ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT))
            ?.toString(),
        postTime = sbn.postTime,
        ongoing = notification.flags and Notification.FLAG_ONGOING_EVENT != 0,
        clearable = sbn.isClearable,
        groupSummary = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0,
        appInfo = extras.getParcelable(EXTRA_APP_INFO, ApplicationInfo::class.java),
    )
} catch (failure: RuntimeException) {
    Log.w(TAG, "A notification of ${sbn.packageName} cannot be read (${failure.javaClass.simpleName})")
    null
}

// Trap: package visibility hides most posting apps from the launcher, so their icon cannot be looked
// up by name. Every notification carries its app's ApplicationInfo under this hidden key, which
// Notification.Builder recovers it by; an icon loaded through it needs no visibility.
private const val EXTRA_APP_INFO = "android.appInfo"

internal const val TAG = "CueTvNotifications"
