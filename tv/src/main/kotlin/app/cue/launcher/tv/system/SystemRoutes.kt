package app.cue.launcher.tv.system

import android.app.SearchManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Log
import kotlin.coroutines.cancellation.CancellationException

// The system screens the header opens, each tried in the order of 03-IMPLEMENTACE.md §10.
internal enum class SystemRoute {
    GlobalSearch,
    Assist,
    WebSearch,

    // Google TV's own "Choose an account" screen, the one its home opens from the avatar. It is
    // launcherx's exported answer to Play services' profile picker delegation, not a public API, so
    // it is offered only where it resolves and backed by the account settings.
    ProfileChooser,
    ProfileSettings,
    AccountSettings,
    Settings,
    DeveloperOptions,
    AccessibilityDetails,
    AccessibilitySettings,
}

internal val searchRoutes = listOf(SystemRoute.GlobalSearch, SystemRoute.Assist, SystemRoute.WebSearch)
internal val manageProfilesRoutes =
    listOf(SystemRoute.ProfileSettings, SystemRoute.AccountSettings, SystemRoute.Settings)
internal val switchProfileRoutes = listOf(SystemRoute.ProfileChooser) + manageProfilesRoutes

// The first route whose intent starts, or null when none did. Nothing a route throws may reach the
// home screen: no handler, a handler that refuses the caller, a stub that throws.
@Suppress("TooGenericExceptionCaught")
internal fun <I : Any> firstStarted(routes: List<SystemRoute>, intentOf: (SystemRoute) -> I, start: (I) -> Unit) =
    routes.firstOrNull { route ->
        try {
            start(intentOf(route))
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            false
        }
    }

internal fun Context.openFirst(routes: List<SystemRoute>): SystemRoute? =
    firstStarted(routes, ::intentOf) { startActivity(it) }
        .also { Log.i(TAG, "Opened ${it ?: "nothing"} of $routes") }

// A settings screen starts a task of its own: an older settings task brought forward would put its
// history between the screen and the way back home (01-UX-CHOVANI.md §9).
internal fun intentOf(route: SystemRoute): Intent = when (route) {
    SystemRoute.GlobalSearch -> Intent(SearchManager.INTENT_ACTION_GLOBAL_SEARCH)
    SystemRoute.Assist -> Intent(Intent.ACTION_ASSIST)
    SystemRoute.WebSearch -> Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, "")
    SystemRoute.ProfileChooser -> Intent(PROFILE_PICKER_ACTION).setComponent(PROFILE_CHOOSER)
    SystemRoute.ProfileSettings -> Intent(USER_SETTINGS_ACTION).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
    SystemRoute.AccountSettings -> Intent(Settings.ACTION_SYNC_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
    SystemRoute.Settings -> Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
    SystemRoute.DeveloperOptions ->
        Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
    SystemRoute.AccessibilityDetails ->
        Intent(ACCESSIBILITY_DETAILS_ACTION).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
    SystemRoute.AccessibilitySettings ->
        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
}.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

// What the profile panel can know without privileges is little: an app is shown neither the TV's
// other profiles nor the name of its own (UserManager wants MANAGE_USERS or QUERY_USERS for both),
// only whether Google TV's chooser is there to switch.
internal data class ProfileInfo(val canSwitch: Boolean)

internal fun Context.profileInfo(): ProfileInfo {
    val flags = PackageManager.ResolveInfoFlags.of(0)
    return ProfileInfo(canSwitch = packageManager.resolveActivity(intentOf(SystemRoute.ProfileChooser), flags) != null)
}

// Settings.ACTION_USER_SETTINGS is hidden from the SDK, but the action is what TV settings answer
// with "Accounts & profiles"; the public sync settings lead to the same screen on Google TV.
private const val USER_SETTINGS_ACTION = "android.settings.USER_SETTINGS"

// Settings.ACTION_ACCESSIBILITY_DETAILS_SETTINGS is a system API; phones answer it with one service's
// own screen, Android TV's settings do not.
private const val ACCESSIBILITY_DETAILS_ACTION = "android.settings.ACCESSIBILITY_DETAILS_SETTINGS"
private const val PROFILE_PICKER_ACTION = "com.google.android.gms.account.ProfilePickerDelegation"
private val PROFILE_CHOOSER = ComponentName(
    "com.google.android.apps.tv.launcherx",
    "com.google.android.apps.tv.launcherx.profile.chooser.ProfileChooserActivity",
)
private const val TAG = "CueTvSystem"
