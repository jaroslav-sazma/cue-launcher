package app.cue.launcher.tv.helper

import android.annotation.SuppressLint
import android.content.AttributionSource
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.media.session.MediaController
import android.media.session.MediaSession
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import java.lang.reflect.Method

// The hidden system services the helper reaches, from a process the system did not start as an app:
// no Context, only the binders the service manager hands out. Kept thin and by name, since the
// interfaces are not in the SDK; each call answers or throws, and the helper decides what follows.
// Lint's hidden-API checks assume an app: app_process under the shell runs without that policy.
@Suppress("MagicNumber", "TooManyFunctions") // argument counts, which tell the hidden methods apart; one per call
@SuppressLint("PrivateApi", "SoonBlockedPrivateApi", "DiscouragedPrivateApi", "BlockedPrivateApi")
internal class HelperSystem : MediaSessions {
    private val activityManager: Any = service("android.app.ActivityManager", "getService")
    private val packageManager: Any = service("android.app.ActivityThread", "getPackageManager")

    fun currentUser(): Int {
        val byId = activityManager.method("getCurrentUserId", 0)
        if (byId != null) return byId.invoke(activityManager) as Int
        val info = requireNotNull(activityManager.required("getCurrentUser", 0).invoke(activityManager))
        return info.javaClass.getField("id").getInt(info)
    }

    fun isUserRunning(user: Int): Boolean =
        activityManager.required("isUserRunning", 2).invoke(activityManager, user, 0) as Boolean

    // Null when the package is not installed in that profile.
    fun packageUid(packageName: String, user: Int): Int? {
        val call = packageManager.required("getPackageUid", 3)
        val uid = call.invoke(packageManager, packageName, call.flags(0), user) as Int
        return uid.takeIf { it >= 0 }
    }

    fun signers(packageName: String, user: Int): List<ByteArray>? {
        val call = packageManager.required("getPackageInfo", 3)
        val flags = call.flags(PackageManager.GET_SIGNING_CERTIFICATES)
        val signing = call.invoke(packageManager, packageName, flags, user)
            ?.let { info -> info.javaClass.getField("signingInfo").get(info) }
        return signing?.let { (it.javaClass.getMethod("getApkContentsSigners").invoke(it) as Array<*>) }
            ?.map { requireNotNull(it).javaClass.getMethod("toByteArray").invoke(it) as ByteArray }
    }

    fun providerPackage(authority: String, user: Int): String? {
        val call = packageManager.required("resolveContentProvider", 3)
        return call.invoke(packageManager, authority, call.flags(0), user)
            ?.let { info -> info.javaClass.getField("packageName").get(info) as String? }
    }

    // The provider of that profile, called the way `content call` does; the external reference is
    // given back at once.
    fun callProvider(authority: String, user: Int, method: String, extras: Bundle): Bundle? {
        val token = Binder()
        val holder = activityManager.required("getContentProviderExternal", 4)
            .invoke(activityManager, authority, user, token, TAG)
        try {
            val provider = holder?.let { it.javaClass.getField("provider").get(it) }
            return provider?.let { target ->
                val call = target.javaClass.methods.single {
                    it.name == "call" && it.parameterTypes.size == 5 &&
                        it.parameterTypes[0] == AttributionSource::class.java
                }
                val caller = AttributionSource.Builder(Process.myUid()).setPackageName(SHELL_PACKAGE).build()
                call.invoke(target, caller, authority, method, null, extras) as Bundle?
            }
        } finally {
            if (holder != null) {
                activityManager.method("removeContentProviderExternalAsUser", 3)
                    ?.invoke(activityManager, authority, token, user)
            }
        }
    }

    fun observeForeground(onChange: (uid: Int, foreground: Boolean) -> Unit) {
        val proxy = listener(PROCESS_OBSERVER, "onForegroundActivitiesChanged") { data ->
            data.readInt()
            val uid = data.readInt()
            onChange(uid, data.readBoolean())
        }
        activityManager.required("registerProcessObserver", 1).invoke(activityManager, proxy)
    }

    // The profile's active media sessions, as `cmd media_session` lists them: the shell holds
    // MEDIA_CONTENT_CONTROL, and INTERACT_ACROSS_USERS_FULL for another profile's.
    override fun mediaSessions(user: Int): List<MediaSession.Token> =
        (sessionManager.required("getSessions", 2).invoke(sessionManager, null, user) as List<*>)
            .filterIsInstance<MediaSession.Token>()

    // onChange runs on a binder thread whenever the profile's sessions change; the handle unfollows.
    override fun followMediaSessions(user: Int, onChange: () -> Unit): Any {
        val proxy = listener(SESSIONS_LISTENER, "onActiveSessionsChanged") { onChange() }
        sessionManager.required("addSessionsListener", 3).invoke(sessionManager, proxy, null, user)
        return proxy
    }

    override fun unfollowMediaSessions(handle: Any) {
        sessionManager.required("removeSessionsListener", 1).invoke(sessionManager, handle)
    }

    // The controller only asks the context for the package to register its callbacks under.
    override fun mediaController(token: MediaSession.Token): MediaController =MediaController(shellContext, token)

    private val sessionManager: Any by lazy {
        val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java)
            .invoke(null, MEDIA_SESSION_SERVICE) as IBinder
        requireNotNull(
            Class.forName("$SESSION_MANAGER\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, binder),
        ) { "No $MEDIA_SESSION_SERVICE" }
    }

    private val shellContext = object : ContextWrapper(null) {
        override fun getPackageName(): String = SHELL_PACKAGE

        override fun getOpPackageName(): String = SHELL_PACKAGE
    }

    // Trap: the system's callback interfaces are not in the SDK, so their Stubs cannot be extended; a
    // plain binder answers their transactions instead, wrapped in the generated proxy only for the
    // registration's parameter type. The transaction code is read from the Stub, since its place in
    // the interface varies.
    private fun listener(descriptor: String, method: String, onCall: (Parcel) -> Unit): Any {
        val stub = Class.forName("$descriptor\$Stub")
        val code = stub.getDeclaredField("TRANSACTION_$method").apply { isAccessible = true }.getInt(null)
        val listener = object : Binder() {
            override fun onTransact(transaction: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                if (transaction !in FIRST_CALL..LAST_CALL) return super.onTransact(transaction, data, reply, flags)
                if (transaction == code) {
                    data.enforceInterface(descriptor)
                    onCall(data)
                }
                return true
            }
        }
        return requireNotNull(stub.getMethod("asInterface", IBinder::class.java).invoke(null, listener))
    }

    private companion object {
        const val TAG = "CueTvHelper"
        const val SHELL_PACKAGE = "com.android.shell"
        const val PROCESS_OBSERVER = "android.app.IProcessObserver"
        const val SESSION_MANAGER = "android.media.session.ISessionManager"
        const val SESSIONS_LISTENER = "android.media.session.IActiveSessionsListener"
        const val MEDIA_SESSION_SERVICE = "media_session"
        const val FIRST_CALL = IBinder.FIRST_CALL_TRANSACTION
        const val LAST_CALL = IBinder.LAST_CALL_TRANSACTION
    }
}

private fun Any.method(name: String, arguments: Int): Method? =
    javaClass.methods.firstOrNull { it.name == name && it.parameterTypes.size == arguments }

private fun Any.required(name: String, arguments: Int): Method =
    method(name, arguments) ?: throw NoSuchMethodException("$name with $arguments arguments")

// The flags argument is an int on some releases and a long on others.
private fun Method.flags(value: Int): Any =
    if (parameterTypes[1] == Long::class.javaPrimitiveType) value.toLong() else value

private fun service(owner: String, getter: String): Any =
    requireNotNull(Class.forName(owner).getMethod(getter).invoke(null)) { "No $getter" }
