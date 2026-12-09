package app.cue.launcher.tv.homeservice

import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Process
import android.provider.Settings
import app.cue.launcher.tv.helper.HelperProtocol
import app.cue.launcher.tv.system.SystemRoute
import app.cue.launcher.tv.system.firstStarted
import app.cue.launcher.tv.system.intentOf
import kotlinx.coroutines.flow.StateFlow

// Whether the TV lets the launcher be started on its own. Only some vendors have such an app op (TCL,
// Xiaomi); without it, Unknown.
enum class AutoStart { Unknown, Allowed, Blocked }

internal data class ServiceName(val packageName: String, val className: String)

// What the home switch reads and asks of the system; the JVM tests replace it.
internal interface HomeServiceSystem {
    val service: ServiceName

    val user: Int

    val connected: StateFlow<Boolean>

    // The system's list of enabled accessibility services, as stored.
    fun enabledServices(): String?

    fun autoStart(): AutoStart

    // False when the service is not connected, so it cannot switch itself off.
    fun disable(): Boolean

    fun openSettings(): Boolean
}

internal class AndroidHomeService(private val context: Context) : HomeServiceSystem {
    override val service = ServiceName(context.packageName, CueHomeService::class.java.name)

    override val user: Int = HelperProtocol.userOf(Process.myUid())

    override val connected: StateFlow<Boolean> = HomeServiceLink.connected

    override fun enabledServices(): String? =
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)

    override fun autoStart(): AutoStart {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return AutoStart.Unknown
        return autoStartOf({ op -> ops.checkOpNoThrow(op, Process.myUid(), context.packageName) })
    }

    override fun disable(): Boolean = HomeServiceLink.disableRunning()

    // The service's own screen where the TV has one, which Android TV's settings do not; their list
    // of services otherwise.
    override fun openSettings(): Boolean {
        val ours = ComponentName(context, CueHomeService::class.java).flattenToString()
        val intentOf = { route: SystemRoute ->
            intentOf(route).apply {
                if (route == SystemRoute.AccessibilityDetails) putExtra(Intent.EXTRA_COMPONENT_NAME, ours)
            }
        }
        return firstStarted(accessibilityRoutes, intentOf) { context.startActivity(it) } != null
    }
}

// Null where the TV does not keep one.
internal fun bootCountOf(context: Context): Int? = Settings.Global
    .getInt(context.contentResolver, Settings.Global.BOOT_COUNT, NO_BOOT_COUNT)
    .takeIf { it != NO_BOOT_COUNT }

private const val NO_BOOT_COUNT = -1

private val accessibilityRoutes = listOf(SystemRoute.AccessibilityDetails, SystemRoute.AccessibilitySettings)

// Entries are package/class, the class maybe short (".Name"), joined by ':'.
internal fun servicesIn(setting: String?): List<ServiceName> = setting.orEmpty().split(':').mapNotNull { entry ->
    val parts = entry.split('/')
    if (parts.size != 2 || parts.any(String::isEmpty)) return@mapNotNull null
    val (packageName, className) = parts
    ServiceName(packageName, if (className.startsWith('.')) packageName + className else className)
}

internal fun enabledIn(setting: String?, ours: ServiceName): Boolean = ours in servicesIn(setting)

// Vendors name the op their own way, and an op this system does not know throws. TCL's is AUTO_START,
// which checkOpNoThrow reads, "ignore" until allowed; the others are guesses, so Unknown is no proof
// the TV lets the launcher start. A vendor's AppOpsService may throw anything else too; that name is
// skipped as well.
internal val AUTO_START_OPS = listOf("android:auto_start", "AUTO_START", "android:AUTO_START")

@Suppress("TooGenericExceptionCaught") // a vendor's app ops may fail in any way; the name is skipped
internal fun autoStartOf(modeOf: (String) -> Int, ops: List<String> = AUTO_START_OPS): AutoStart {
    for (op in ops) {
        val mode = try {
            modeOf(op)
        } catch (_: RuntimeException) {
            continue
        }
        return if (mode == AppOpsManager.MODE_ALLOWED) AutoStart.Allowed else AutoStart.Blocked
    }
    return AutoStart.Unknown
}

internal const val LIST_USERS = "pm list users"

internal fun userIdsOf(listing: String): List<Int> =
    USER_INFO.findAll(listing).map { it.groupValues[1].toInt() }.distinct().toList()

// For every profile that has the launcher, so a profile's own switch needs nothing more. A system
// without the op refuses the command and nothing changes, and the user it refused is reported
// (refusedUsersOf): the op the TV reads may not be the one written. Null when there is nothing to run.
internal fun autoStartCommand(users: List<Int>, packageName: String): String? {
    if (users.isEmpty() || !PACKAGE.matches(packageName)) return null
    return users.joinToString("; ") { user ->
        "pm path --user $user $packageName >/dev/null 2>&1 && " +
            "{ cmd appops set --user $user $packageName AUTO_START allow >/dev/null 2>&1 || echo $REFUSED$user; }"
    }
}

internal fun refusedUsersOf(output: String): List<Int> =
    REFUSED_USER.findAll(output).map { it.groupValues[1].toInt() }.distinct().toList()

// Trap: the system binds an enabled service again only when the set of enabled services changes, and
// the same set written again, in any order or form, is no change; so ours is taken off and put back,
// which drops a bind the TV refused or left hanging and binds anew. No single write can do that. The
// second write runs whatever the first did, so the list ends as it was. Null unless ours is on the
// list and the list is safe to quote.
internal fun rebindCommand(setting: String?, ours: ServiceName, user: Int): String? {
    if (setting == null || !enabledIn(setting, ours) || !SAFE_SETTING.matches(setting)) return null
    val others = setting.split(':').filter { servicesIn(it).singleOrNull() != ours }.joinToString(":")
    val put = "settings --user $user put secure ${Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES}"
    return "$put '$others' >/dev/null 2>&1; $put '$setting' >/dev/null 2>&1"
}

// Trap: a connection that ends mid-command — the screen's stop, a new connection cancelling this one —
// makes adbd hang up on the shell, which would end it after the first write of a rebind and leave
// the service off the list. So the shell ignores the hang-up first, and the children it starts
// inherit that; their output goes nowhere, and the shell ignores SIGPIPE too, so a refusal it reports
// into a closed stream cannot end it either.
internal fun allowStartCommand(grant: String, rebind: String? = null): String =
    "trap '' HUP PIPE; " + listOfNotNull(grant, rebind).joinToString("; ")

private const val REFUSED = "CUE_FAIL:"
private val REFUSED_USER = Regex("$REFUSED(\\d+)")
private val USER_INFO = Regex("UserInfo\\{(\\d+):")
private val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
private val SAFE_SETTING = Regex("[A-Za-z0-9_.$/:]+")
