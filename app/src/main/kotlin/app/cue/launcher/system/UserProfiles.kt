package app.cue.launcher.system

import android.app.Application
import android.content.pm.LauncherApps
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import app.cue.launcher.data.scenario.AppProfile
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import java.util.concurrent.ConcurrentHashMap

@Suppress("TooManyFunctions")
@SingleIn(AppScope::class)
@Inject
class UserProfiles(application: Application) {

    private val userManager: UserManager = application.getSystemService(UserManager::class.java)

    private val launcherApps: LauncherApps = application.getSystemService(LauncherApps::class.java)

    val own: UserHandle = Process.myUserHandle()

    fun serialOf(user: UserHandle): Long = userManager.getSerialNumberForUser(user)

    fun userOf(userSerial: Long): UserHandle? = users.get(userSerial)

    // Answers without asking the system, null for a user not looked up yet.
    fun knownUserOf(userSerial: Long): UserHandle? = users.known(userSerial)

    // Asks the system rather than the cache: only this tells a removed profile from a known one.
    fun currentUserOf(userSerial: Long): UserHandle? = users.fresh(userSerial)

    fun forget(userSerial: Long) = users.forget(userSerial)

    fun forgetAll() = users.forgetAll()

    fun isOwn(user: UserHandle): Boolean = user == own

    val ownSerial: Long = serialOf(own)

    private val users = UserSerials(ownSerial, own, userManager::getUserForSerialNumber)

    fun isReadable(user: UserHandle): Boolean =
        !userManager.isQuietModeEnabled(user) && userManager.isUserUnlocked(user)

    // Told by its type, not by being another profile: some phones show a clone profile to the
    // launcher as well, and an action saved for the work profile must never start there.
    fun isWork(user: UserHandle): Boolean =
        launcherApps.getLauncherUserInfo(user)?.userType == UserManager.USER_TYPE_PROFILE_MANAGED

    // The profiles whose apps an action can name: the launcher's own, and the work profile.
    fun actionUsers(): List<UserHandle> = launcherApps.profiles.filter { isOwn(it) || isWork(it) }

    // null is both the launcher's own profile and one an action cannot name, and an action reads null
    // as its own: only a user of actionUsers() may be asked.
    fun appProfileOf(user: UserHandle): AppProfile? = if (!isOwn(user) && isWork(user)) AppProfile.WORK else null

    fun userFor(profile: AppProfile?): UserHandle? = when (profile) {
        null -> own
        AppProfile.WORK -> launcherApps.profiles.firstOrNull(::isWork)
    }
}

// A serial is never given to another user, so a user found for one stays its user until the profile
// is removed; a miss is not kept, as the profile may yet appear.
internal class UserSerials<U : Any>(
    private val ownSerial: Long,
    private val own: U,
    private val lookup: (Long) -> U?,
) {
    private val found = ConcurrentHashMap<Long, U>()

    // Guarded by this. A lookup a forget overtook may have read the profile just before it went, so
    // what it found is not kept.
    private var generation = 0L

    fun get(serial: Long): U? = known(serial) ?: fresh(serial)

    fun known(serial: Long): U? = if (serial == ownSerial) own else found[serial]

    fun fresh(serial: Long): U? {
        val asked = synchronized(this) { generation }
        val user = lookup(serial)
        synchronized(this) {
            if (asked == generation) {
                if (user == null) found.remove(serial) else found[serial] = user
            }
        }
        return user
    }

    fun forget(serial: Long) {
        synchronized(this) {
            generation++
            found.remove(serial)
        }
    }

    fun forgetAll() {
        synchronized(this) {
            generation++
            found.clear()
        }
    }
}
