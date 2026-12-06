package app.cue.launcher.tv.notifications

import android.content.pm.ApplicationInfo
import androidx.compose.runtime.Immutable

@Immutable
data class TvNotification(
    val key: String,
    val packageName: String,
    val title: String?,
    val text: String?,
    val postTime: Long,
    val ongoing: Boolean,
    val clearable: Boolean,
    val groupSummary: Boolean = false,
    val appInfo: ApplicationInfo? = null,
) {
    val headline: String get() = title?.takeIf { it.isNotBlank() } ?: text.orEmpty()

    val detail: String? get() = text?.takeIf { it.isNotBlank() && !title.isNullOrBlank() }
}

// granted is the access as last measured. Until connected — a listener bound and its full read taken —
// the items are empty without meaning that nothing is posted.
@Immutable
data class NotificationShade(
    val granted: Boolean = false,
    val connected: Boolean = false,
    val items: List<TvNotification> = emptyList(),
) {
    val badge: NotificationBadge? get() = if (granted) notificationBadgeOf(items) else null

    val clearableKeys: List<String> get() = items.map { it.key }
}

@Immutable
data class NotificationBadge(val count: Int) {
    val shown: Int get() = count.coerceAtMost(BADGE_MAX)

    val more: Boolean get() = count > BADGE_MAX
}

// Newest first. A group's summary only repeats its children, a notification with neither title
// nor text has nothing to list — Google TV's own home posts several such to drive its dashboard —
// and one the user cannot clear reports the system's state, not news: a TV sheds a handful of
// those for good (measured on a TCL), and *Clear all* could never empty the panel around them.
internal fun shownNotifications(posted: Collection<TvNotification>): List<TvNotification> = posted
    .filter { it.clearable && !it.groupSummary && (!it.title.isNullOrBlank() || !it.text.isNullOrBlank()) }
    .sortedWith(compareByDescending<TvNotification> { it.postTime }.thenBy { it.key })

internal fun notificationBadgeOf(items: List<TvNotification>): NotificationBadge? =
    items.size.takeIf { it > 0 }?.let(::NotificationBadge)

const val BADGE_MAX = 9
