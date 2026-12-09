package app.cue.launcher.tv.helper

import app.cue.launcher.tv.helper.HelperProtocol.MAIN_USER

internal enum class HelperExit {
    // The main profile's launcher said so: its last switch went off.
    Stopped,

    // No profile has a switch on that needs the helper.
    NoFeatures,

    PackageGone,

    // The provider answering is not the launcher that started the helper.
    SignatureMismatch,

    // The launcher is another build; it starts its own.
    Replaced,

    // The main profile's launcher, which owns the helper, cannot be reached.
    OwnerUnreachable,

    // The main profile's launcher ended, and with no process observer its return, which would bring the
    // hello that hands it the binder again, goes unseen. Its next start starts a helper anew.
    OwnerUnfollowed,
}

// The helper's view of the profiles it serves: what each one's launcher has switched on, and which
// process of that launcher holds the helper's binder, by the token its hello gave. Only the main
// profile's switches keep the helper running: it owns the helper. Each event returns the reason to
// exit, or null to go on. Runs on the helper's one thread.
internal class HelperRoster(private val launcherAppId: Int) {
    private val features = HashMap<Int, HelperFeatures>()
    private val attached = HashMap<Int, Any>()

    // Profiles without the launcher, greeted once in vain; their own launcher appearing still counts.
    private val unreachable = HashSet<Int>()

    var followsProcesses = true

    // token is null when it could not be linked: that process is gone already.
    fun answered(user: Int, switchedOn: HelperFeatures, token: Any?): HelperExit? {
        features[user] = switchedOn
        if (token != null) attached[user] = token else attached -= user
        unreachable -= user
        return verdict()
    }

    fun featuresSet(user: Int, switchedOn: HelperFeatures): HelperExit? {
        features[user] = switchedOn
        return verdict()
    }

    // The main profile's launcher not answering its first hello ends the helper; later it is only away
    // for a moment — restarting, or being updated — and its next appearance brings another hello.
    fun unreachable(user: Int): HelperExit? {
        if (user == MAIN_USER) return if (user in features) null else HelperExit.OwnerUnreachable
        features -= user
        attached -= user
        unreachable += user
        return verdict()
    }

    // False for the death of a process the profile's launcher has replaced since; null is whichever
    // process is attached, or none.
    fun detach(user: Int, token: Any?): Boolean {
        if (token != null && attached[user] !== token) return false
        attached -= user
        return true
    }

    // The launcher's process in that profile ended, detached already. Its switches stand until it says
    // otherwise, unless the profile itself stopped; the package gone from the main profile ends the
    // helper.
    fun launcherDied(user: Int, userRunning: Boolean, packagePresent: Boolean): HelperExit? = when {
        user == MAIN_USER && !packagePresent -> HelperExit.PackageGone
        user == MAIN_USER && !followsProcesses -> HelperExit.OwnerUnfollowed
        else -> {
            if (user != MAIN_USER && !userRunning) features -= user
            verdict()
        }
    }

    // A process of uid came to the foreground: the profile to greet, or null. A profile never greeted
    // is greeted on its first app; the launcher's own process is greeted whenever it is not attached,
    // which is how a launcher that restarted gets the binder back.
    fun helloFor(uid: Int): Int? {
        val user = HelperProtocol.userOf(uid)
        val launcher = HelperProtocol.appIdOf(uid) == launcherAppId
        val fresh = user !in features && user !in unreachable
        return user.takeIf { (launcher && user !in attached) || (!launcher && fresh) }
    }

    // The profiles whose YouTube the helper follows: each one's own switch, while the helper runs.
    fun youtubeUsers(): Set<Int> = features.filterValues { it.youtube }.keys.toSet()

    private fun verdict(): HelperExit? = if (features[MAIN_USER]?.keepRunning == true) null else HelperExit.NoFeatures
}

// One call on the helper's binder, checked before anything acts on it. Only the launcher's own
// app id, in any profile, may call; each profile speaks for itself, and only the main one may stop it.
internal sealed interface HelperCall {
    data object Stop : HelperCall

    data class SetFeatures(val user: Int, val features: HelperFeatures) : HelperCall

    data class Refused(val why: String) : HelperCall
}

// Only for a code HelperProtocol.ours(); the binder machinery's own codes stay Binder's.
internal fun helperCallOf(code: Int, callingUid: Int, launcherAppId: Int, readInt: () -> Int): HelperCall = when {
    HelperProtocol.appIdOf(callingUid) != launcherAppId -> HelperCall.Refused("not the launcher")
    else -> launcherCall(code, HelperProtocol.userOf(callingUid), readInt)
}

private fun launcherCall(code: Int, user: Int, readInt: () -> Int): HelperCall = when (code) {
    HelperProtocol.STOP -> if (user == MAIN_USER) HelperCall.Stop else HelperCall.Refused("stop from a profile")
    HelperProtocol.SET_FEATURES ->
        HelperFeatures.validOrNull(readInt())?.let { HelperCall.SetFeatures(user, it) }
            ?: HelperCall.Refused("unknown features")
    else -> HelperCall.Refused("unknown call")
}
