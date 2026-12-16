package app.cue.launcher.tv.helper

import android.annotation.SuppressLint
import android.net.LocalServerSocket
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.RemoteException
import android.util.Log
import app.cue.launcher.tv.helper.HelperProtocol.MAIN_USER
import java.io.File
import java.io.IOException
import kotlin.system.exitProcess

// The helper's entry, run by app_process under the shell's uid from the launcher's own APK (see
// helperStartCommand); the release build keeps the name. It lives outside every app process, so the
// launcher talks to it only through the binder its hello hands over, and it ends itself whenever
// nothing is left for it to do. It keeps to the platform and the Kotlin standard library: no
// coroutines, no DI, no Compose (HelperClassesTest).
object HelperMain {
    // Trap: no delegation to the previous handler on purpose — app_process's reports a crash and kills
    // the process by signal, where the helper ends with its reason logged and its own exit code.
    @SuppressLint("DefaultUncaughtExceptionDelegation")
    @JvmStatic
    @Suppress("TooGenericExceptionCaught") // whatever a hidden API throws ends the helper with a reason, not a crash
    fun main(argv: Array<String>) {
        Thread.setDefaultUncaughtExceptionHandler { _, failure -> failed(failure) }
        try {
            serve(argv)
        } catch (failure: Throwable) {
            failed(failure)
        }
    }

    private fun serve(argv: Array<String>) {
        val args = HelperArgs.parse(argv.toList()) ?: run {
            Log.e(TAG, "Refusing to start: malformed arguments")
            exitProcess(EXIT_MALFORMED)
        }
        // Trap: the abstract socket is the lock, and it lives exactly as long as this process; kept in
        // a field, since a collected socket would close and let a second helper in.
        lock = try {
            LocalServerSocket(HelperProtocol.lockName(args.packageName))
        } catch (_: IOException) {
            Log.i(TAG, "A helper for this launcher already runs")
            exitProcess(0)
        }
        yieldToOomKiller()
        killOrphanedCobaltLogs()
        Looper.prepare()
        Helper(args, HelperSystem()).start()
        Looper.loop()
    }

    // Trap: lmkd does not track this process, which no activity manager registered, so the value only
    // matters to the kernel's OOM killer; the -1000 inherited from adbd would make the helper, and
    // whatever it forks, unkillable.
    private fun yieldToOomKiller() {
        try {
            File("/proc/self/oom_score_adj").writeText(OOM_SCORE_ADJ)
        } catch (_: IOException) {
            Log.w(TAG, "The OOM score could not be raised")
        }
    }

    private fun failed(failure: Throwable): Nothing {
        Log.e(TAG, "Exiting: failed (${failure.javaClass.simpleName})")
        exitProcess(EXIT_FAILED)
    }

    @Suppress("unused")
    private var lock: LocalServerSocket? = null

    private const val EXIT_FAILED = 1
    private const val EXIT_MALFORMED = 2
    private const val OOM_SCORE_ADJ = "800"
}

// Everything happens on the looper of the thread main() runs on; binder threads only post to it.
@Suppress("TooManyFunctions") // one per event the helper's thread handles
private class Helper(private val args: HelperArgs, private val system: HelperSystem) {
    private val handler = Handler(requireNotNull(Looper.myLooper()))
    private lateinit var roster: HelperRoster
    private var launcherAppId = 0
    private val youtube = HelperYoutube(system, handler, args.target, ::deliver)

    private val binder = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (!HelperProtocol.ours(code)) return super.onTransact(code, data, reply, flags)
            data.enforceInterface(HelperProtocol.DESCRIPTOR)
            val done = when (val call = helperCallOf(code, getCallingUid(), launcherAppId) { data.readInt() }) {
                is HelperCall.Refused -> throw SecurityException("Refused: ${call.why}")
                // Delayed, so the reply leaves before the process does.
                HelperCall.Stop -> true.also { handler.postDelayed({ exit(HelperExit.Stopped) }, REPLY_GRACE_MILLIS) }
                is HelperCall.SetFeatures -> true.also {
                    handler.post {
                        Log.i(TAG, "Profile ${call.user} switched on ${call.features.bits}")
                        decide(roster.featuresSet(call.user, call.features))
                    }
                }
            }
            reply?.writeNoException()
            reply?.writeInt(if (done) HelperProtocol.REPLY_DONE else 0)
            return true
        }
    }

    @Suppress("TooGenericExceptionCaught") // a hidden API may fail in any way; the helper goes on without it
    fun start() {
        launcherAppId = system.packageUid(args.packageName, MAIN_USER)?.let(HelperProtocol::appIdOf)
            ?: exit(HelperExit.PackageGone)
        roster = HelperRoster(launcherAppId)
        Log.i(TAG, "Started, protocol ${args.identity.protocol}")
        try {
            system.observeForeground { uid, foreground -> handler.post { onForeground(uid, foreground) } }
        } catch (failure: ReflectiveOperationException) {
            unfollowed(failure)
        } catch (failure: RuntimeException) {
            unfollowed(failure)
        }
        hello(MAIN_USER)
        val current = runCatching { system.currentUser() }.getOrDefault(MAIN_USER)
        if (current != MAIN_USER) hello(current)
    }

    private fun unfollowed(failure: Exception) {
        Log.w(TAG, "Processes are not followed (${failure.javaClass.simpleName}); it ends with the launcher")
        roster.followsProcesses = false
    }

    private fun onForeground(uid: Int, foreground: Boolean) {
        if (foreground) {
            roster.helloFor(uid)?.let(::hello)
            youtube.returned(uid)
        } else {
            youtube.left(uid)
        }
    }

    @Suppress("TooGenericExceptionCaught") // a hidden API may fail in any way; a failed hello is no answer
    private fun hello(user: Int) {
        when (ownerIn(user)) {
            // Also a profile still locked after it started: its first app comes before the launcher
            // shows there, and the launcher's own appearance greets it again.
            Owner.Missing -> {
                if (user == MAIN_USER) exit(HelperExit.PackageGone)
                Log.i(TAG, "Profile $user has no launcher to greet")
                return decide(roster.unreachable(user))
            }
            Owner.Foreign -> {
                if (user == MAIN_USER) exit(HelperExit.SignatureMismatch)
                return decide(roster.unreachable(user))
            }
            Owner.Ours -> Unit
        }
        val extras = Bundle().apply {
            putBinder(HelperProtocol.KEY_BINDER, binder)
            putInt(HelperProtocol.KEY_PROTOCOL, args.identity.protocol)
            putLong(HelperProtocol.KEY_VERSION_CODE, args.identity.versionCode)
            putLong(HelperProtocol.KEY_STAMP, args.identity.stamp)
        }
        val reply = try {
            system.callProvider(args.authority, user, HelperProtocol.METHOD_HELLO, extras)
        } catch (failure: ReflectiveOperationException) {
            null.also { Log.w(TAG, "Hello to profile $user failed (${failure.cause?.javaClass?.simpleName})") }
        } catch (failure: RuntimeException) {
            null.also { Log.w(TAG, "Hello to profile $user failed (${failure.javaClass.simpleName})") }
        }
        when (reply?.getString(HelperProtocol.KEY_STATUS)) {
            HelperProtocol.STATUS_REPLACED -> exit(HelperExit.Replaced)
            HelperProtocol.STATUS_ATTACHED -> attached(user, reply)
            else -> {
                Log.w(TAG, "Profile $user did not answer")
                decide(roster.unreachable(user))
            }
        }
    }

    private fun attached(user: Int, reply: Bundle) {
        val features = HelperFeatures.validOrNull(reply.getInt(HelperProtocol.KEY_FEATURES)) ?: HelperFeatures.NONE
        val token = reply.getBinder(HelperProtocol.KEY_TOKEN)
        Log.i(TAG, "Profile $user attached")
        val linked = token != null && try {
            token.linkToDeath({ handler.post { launcherDied(user, token) } }, 0)
            true
        } catch (_: RemoteException) {
            false
        }
        decide(roster.answered(user, features, token.takeIf { linked }))
        if (!linked) launcherDied(user, null)
    }

    private fun launcherDied(user: Int, token: IBinder?) {
        if (!roster.detach(user, token)) return
        Log.i(TAG, "The launcher in profile $user ended")
        val running = runCatching { system.isUserRunning(user) }.getOrDefault(true)
        val present = launcherInstalled() ?: true
        decide(roster.launcherDied(user, running, present))
        // The package may still be listed while its uninstall kills the process.
        if (user == MAIN_USER) handler.postDelayed(::recheckPackage, RECHECK_MILLIS)
    }

    private fun recheckPackage() {
        if (launcherInstalled() == false) exit(HelperExit.PackageGone)
    }

    private fun launcherInstalled(): Boolean? = runCatching { system.packageUid(args.packageName, MAIN_USER) != null }
        .getOrNull()

    // The provider must belong to the package that started the helper, signed with the key it named:
    // once the launcher is uninstalled, another app may take the authority.
    private fun ownerIn(user: Int): Owner = try {
        when {
            system.packageUid(args.packageName, user) == null -> Owner.Missing
            system.providerPackage(args.authority, user) != args.packageName -> Owner.Foreign
            system.signers(args.packageName, user)?.let(::signingDigestOf) != args.signingDigest -> Owner.Foreign
            else -> Owner.Ours
        }
    } catch (failure: ReflectiveOperationException) {
        Log.w(TAG, "Profile $user could not be checked (${failure.cause?.javaClass?.simpleName})")
        Owner.Missing
    }

    // Every change of the roster comes through here, so YouTube follows exactly its profiles.
    private fun decide(exit: HelperExit?) {
        if (exit != null) exit(exit)
        youtube.follow(roster.youtubeUsers())
    }

    // Only to the launcher the hello found in that profile: the authority may have changed hands since.
    @Suppress("TooGenericExceptionCaught") // a hidden API may fail in any way; the event is lost, not the helper
    private fun deliver(user: Int, method: String, extras: Bundle) {
        if (ownerIn(user) != Owner.Ours) return
        try {
            system.callProvider(args.authority, user, method, extras)
        } catch (failure: ReflectiveOperationException) {
            Log.w(TAG, "$method to profile $user failed (${failure.cause?.javaClass?.simpleName})")
        } catch (failure: RuntimeException) {
            Log.w(TAG, "$method to profile $user failed (${failure.javaClass.simpleName})")
        }
    }

    private fun exit(reason: HelperExit): Nothing {
        Log.i(TAG, "Exiting: $reason")
        youtube.stop()
        exitProcess(0)
    }

    private enum class Owner { Ours, Foreign, Missing }

    private companion object {
        const val REPLY_GRACE_MILLIS = 200L
        const val RECHECK_MILLIS = 5_000L
    }
}

private const val TAG = "CueTvHelper"
