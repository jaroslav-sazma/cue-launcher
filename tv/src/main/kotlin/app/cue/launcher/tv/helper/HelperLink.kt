package app.cue.launcher.tv.helper

import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import android.os.RemoteException
import android.util.Log
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

sealed interface HelperState {
    // Nothing heard in this process yet.
    data object Unknown : HelperState

    data object Starting : HelperState

    // Its binder is held and alive.
    data object Running : HelperState

    // It ended, or a start found none answering.
    data object Stopped : HelperState

    // Another build's helper said hello and was told to go; the main profile starts its own.
    data object Replaced : HelperState
}

// What a profile's launcher asks of the helper; the JVM tests replace it.
interface HelperControl {
    val state: StateFlow<HelperState>

    fun starting()

    fun startFailed()

    suspend fun setFeatures(features: HelperFeatures): Boolean

    suspend fun stop(): Boolean
}

internal val HelperControl.running: Boolean get() = state.value == HelperState.Running

internal suspend fun HelperControl.awaitRunning(millis: Long): Boolean =
    running || withTimeoutOrNull(millis) { state.first { it == HelperState.Running } } != null

// The helper's binder in this profile's process, handed over by its hello through HelperProvider.
// Death of the binder is the truth about "running"; switching the last switch off is a call on it,
// so it works with USB debugging long gone.
@SingleIn(AppScope::class)
@Inject
class HelperLink : HelperControl {
    private val mutableState = MutableStateFlow<HelperState>(HelperState.Unknown)
    override val state: StateFlow<HelperState> = mutableState.asStateFlow()

    // Given to the helper with each hello: its death tells the helper this process ended.
    internal val token: IBinder = Binder()

    @Volatile
    private var binder: IBinder? = null

    internal fun attach(helper: IBinder) {
        val previous = synchronized(this) { binder.also { binder = helper } }
        if (previous != null && previous !== helper) previous.unlink()
        try {
            helper.linkToDeath(death, 0)
            mutableState.value = HelperState.Running
        } catch (_: RemoteException) {
            dropped(helper)
        }
    }

    internal fun replaced() {
        mutableState.value = HelperState.Replaced
    }

    override fun starting() {
        mutableState.update { if (it == HelperState.Running) it else HelperState.Starting }
    }

    override fun startFailed() {
        mutableState.compareAndSet(HelperState.Starting, HelperState.Stopped)
    }

    override suspend fun setFeatures(features: HelperFeatures): Boolean = transact(HelperProtocol.SET_FEATURES) {
        writeInt(features.bits)
    }

    // The helper ends a moment after its reply: a switch turned on again meanwhile starts another one
    // rather than talk to this one.
    override suspend fun stop(): Boolean {
        val target = binder ?: return false
        return transact(HelperProtocol.STOP, target) {}.also { if (it) dropped(target) }
    }

    @Suppress("TooGenericExceptionCaught") // readException() rethrows whatever the helper threw
    private suspend fun transact(code: Int, to: IBinder? = binder, write: Parcel.() -> Unit): Boolean {
        val target = to ?: return false
        return withContext(Dispatchers.IO) {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(HelperProtocol.DESCRIPTOR)
                data.write()
                target.transact(code, data, reply, 0)
                reply.readException()
                reply.readInt() == HelperProtocol.REPLY_DONE
            } catch (failure: RemoteException) {
                false.also { Log.w(TAG, "The helper did not take call $code (${failure.javaClass.simpleName})") }
            } catch (failure: RuntimeException) {
                false.also { Log.w(TAG, "The helper refused call $code (${failure.javaClass.simpleName})") }
            } finally {
                data.recycle()
                reply.recycle()
            }
        }
    }

    private val death = object : IBinder.DeathRecipient {
        override fun binderDied() = Unit

        override fun binderDied(who: IBinder) {
            dropped(who)
        }
    }

    private fun dropped(helper: IBinder) {
        val current = synchronized(this) { (binder === helper).also { if (it) binder = null } }
        if (current) mutableState.value = HelperState.Stopped
    }

    private fun IBinder.unlink() {
        try {
            unlinkToDeath(death, 0)
        } catch (_: NoSuchElementException) {
            // Never linked, or dead already.
        }
    }

    private companion object {
        const val TAG = "CueTvHelperLink"
    }
}

internal sealed interface HelloVerdict {
    data object Attach : HelloVerdict

    data object Replace : HelloVerdict

    data class Refuse(val why: String) : HelloVerdict
}

// Only the shell's uid may say hello; a helper of any other build is replaced rather than spoken to.
internal fun helloVerdictOf(
    callingUid: Int,
    own: HelperIdentity,
    theirs: HelperIdentity?,
    binder: Boolean,
): HelloVerdict =
    when {
        callingUid != Process.SHELL_UID -> HelloVerdict.Refuse("not the shell")
        theirs == null || !binder -> HelloVerdict.Refuse("malformed hello")
        theirs != own -> HelloVerdict.Replace
        else -> HelloVerdict.Attach
    }
