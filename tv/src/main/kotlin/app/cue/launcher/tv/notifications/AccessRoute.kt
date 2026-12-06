package app.cue.launcher.tv.notifications

import android.content.ComponentName
import android.content.Intent
import android.provider.Settings

// The screens that grant notification access, in the order they are tried: the launcher's own page,
// then the list of all listeners. Google TV ships neither on many TVs; access is then granted once
// over adb, which the panel spells out.
enum class AccessRoute { Detail, List }

internal fun accessRouteOf(resolves: (AccessRoute) -> Boolean): AccessRoute? = AccessRoute.entries.firstOrNull(resolves)

// A settings screen starts a task of its own, as the header's system routes do.
internal fun accessIntentOf(route: AccessRoute, component: ComponentName): Intent = when (route) {
    AccessRoute.Detail -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
        .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component.flattenToString())
    AccessRoute.List -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
}.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
