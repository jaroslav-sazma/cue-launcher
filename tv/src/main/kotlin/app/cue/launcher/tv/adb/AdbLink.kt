package app.cue.launcher.tv.adb

import android.content.ContentResolver
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.GeneralSecurityException
import java.security.ProviderException
import kotlin.coroutines.cancellation.CancellationException

sealed interface AdbLinkState {
    // Nothing tried since the process started.
    data object Unknown : AdbLinkState

    data object Connecting : AdbLinkState

    data object Ready : AdbLinkState

    // USB debugging is switched off, or nothing listens on the port.
    data object DebuggingOff : AdbLinkState

    data class AwaitingApproval(val fingerprint: String) : AdbLinkState

    // The dialog came and was not confirmed, or the key was never offered at all.
    data object NotApproved : AdbLinkState

    // A key that worked days ago at most is refused: allowed once, without Always allow.
    data object NotRemembered : AdbLinkState

    // A key that once worked is refused now: the authorization lapsed or was revoked.
    data object Expired : AdbLinkState

    data object Failed : AdbLinkState
}

interface AdbLinkMemory {
    suspend fun adbConnectedAt(): Long?

    suspend fun recordAdbConnected(atMillis: Long)

    suspend fun forgetAdbConnected()
}

sealed interface ExecOutcome {
    data class Done(val output: String) : ExecOutcome

    data class Unavailable(val state: AdbLinkState) : ExecOutcome
}

// The launcher's own connection to the TV's adbd. Each call is one short connection — dial, AUTH,
// exec:, close — and only one runs at a time. The policy (design §4.3): anything automatic signs
// only; the public key, and with it the dialog on the screen, goes out only from approve(), which
// only the user's Confirm or Try again calls.
@Suppress("LongParameterList") // the seams the JVM tests replace
class AdbLink(
    private val dialer: AdbDialer,
    // Trap: adb does not authenticate the daemon, so while USB debugging is off any app may listen on
    // the port, pass for adbd and have the key sign its tokens. Nothing is dialled then.
    private val debuggingOn: () -> Boolean,
    private val keys: AdbKeySource,
    private val keyName: () -> String,
    private val memory: AdbLinkMemory,
    private val clock: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val timeouts: AdbTimeouts = AdbTimeouts(),
    private val warn: (String) -> Unit = { Log.w(TAG, it) },
) {
    private val mutableState = MutableStateFlow<AdbLinkState>(AdbLinkState.Unknown)
    val state: StateFlow<AdbLinkState> = mutableState.asStateFlow()

    private val turn = Mutex()

    // Held by a fingerprint's lookup, which runs outside the turn, and by a deletion from its decision
    // on, so a page never shows the fingerprint of a key deleted right after. Taken after the turn.
    private val keyLock = Mutex()

    // Null when the Keystore cannot make the key.
    suspend fun fingerprint(): String? = keyLock.withLock {
        withContext(io) { (keys.lookUp(create = true, warn) as? KeyLookup.Found)?.key?.fingerprint() }
    }

    // The key goes with the time it last got through, so a key made later is judged as one never
    // accepted. Decided and done inside the turn, so no attempt signs with a key going; true when a
    // key went.
    suspend fun forgetKey(unneeded: suspend () -> Boolean): Boolean = turn.withLock {
        keyLock.withLock {
            unneeded() && withContext(NonCancellable) {
                withContext(io) { keys.deleteOrWarn(warn) }.also { deleted ->
                    if (deleted) {
                        memory.forgetOrWarn(warn)
                        mutableState.value = AdbLinkState.Unknown
                    }
                }
            }
        }
    }

    suspend fun check(): AdbLinkState = verify(offerKey = false)

    suspend fun approve(): AdbLinkState = verify(offerKey = true)

    // A connection is what keeps the authorization alive (it lapses after 7 days without one), so
    // one is made, signature only, once the last is REFRESH_AFTER_MILLIS old. Null when it was
    // recent enough to skip.
    suspend fun refreshIfStale(): AdbLinkState? {
        val last = memory.connectedAtOrNull(warn)
        val recent = last != null && clock() - last in 0 until REFRESH_AFTER_MILLIS
        return if (recent) null else check()
    }

    suspend fun exec(command: String): ExecOutcome = turn.withLock { attemptOrRestore(offerKey = false, command) }

    private suspend fun verify(offerKey: Boolean): AdbLinkState = turn.withLock {
        when (val outcome = attemptOrRestore(offerKey, CHECK_COMMAND)) {
            is ExecOutcome.Unavailable -> outcome.state
            is ExecOutcome.Done ->
                if (SHELL_UID in outcome.output) {
                    AdbLinkState.Ready
                } else {
                    warn("The check did not run as the shell user")
                    AdbLinkState.Failed.also { mutableState.value = it }
                }
        }
    }

    // Holds the turn: called only inside turn.withLock.
    private suspend fun attemptOrRestore(offerKey: Boolean, command: String): ExecOutcome {
        val before = mutableState.value
        return try {
            attempt(offerKey, command)
        } catch (cancelled: CancellationException) {
            // Cut short, it learned nothing: what was known before stands.
            mutableState.value = before
            throw cancelled
        }
    }

    private suspend fun attempt(offerKey: Boolean, command: String): ExecOutcome {
        mutableState.value = AdbLinkState.Connecting
        val outcome = if (!withContext(io) { debuggingOn() }) {
            ExecOutcome.Unavailable(AdbLinkState.DebuggingOff)
        } else {
            // Only approve() makes the key: anything automatic without one has nothing adbd could know.
            when (val found = withContext(io) { keys.lookUp(create = offerKey, warn) }) {
                is KeyLookup.Found -> dialAndRun(found.key, offerKey, command)
                KeyLookup.None -> ExecOutcome.Unavailable(AdbLinkState.NotApproved)
                KeyLookup.Broken -> ExecOutcome.Unavailable(AdbLinkState.Failed)
            }
        }
        currentCoroutineContext().ensureActive()
        mutableState.value = when (outcome) {
            is ExecOutcome.Done -> AdbLinkState.Ready.also { memory.recordOrWarn(clock(), warn) }
            is ExecOutcome.Unavailable -> outcome.state
        }
        return outcome
    }

    private suspend fun dialAndRun(key: AdbKey, offerKey: Boolean, command: String): ExecOutcome {
        val channel = try {
            withContext(io) { dialer.dial() }
        } catch (_: IOException) {
            return ExecOutcome.Unavailable(AdbLinkState.DebuggingOff)
        }
        // A key never accepted is not one that expired, and nor is one refused well inside the 7 days.
        val last = memory.connectedAtOrNull(warn)
        val refused = when {
            last == null -> AdbLinkState.NotApproved
            clock() - last in 0 until NOT_REMEMBERED_WITHIN_MILLIS -> AdbLinkState.NotRemembered
            else -> AdbLinkState.Expired
        }
        val payload = if (offerKey) adbPublicKeyPayload(adbPublicKeyBlob(key.publicKey), keyName()) else null
        val failed = { what: String, failure: Exception ->
            warn("$what (${failure::class.java.simpleName}: ${failure.message})")
            ExecOutcome.Unavailable(AdbLinkState.Failed)
        }
        return try {
            channel.closingOnCancel(io) {
                val client = AdbClient(it, timeouts)
                val handshake = client.handshake(key, payload) {
                    mutableState.value = AdbLinkState.AwaitingApproval(key.fingerprint())
                }
                when (handshake) {
                    is AdbHandshake.Connected -> ExecOutcome.Done(client.exec(handshake.peer, command))
                    AdbHandshake.SignatureRefused -> ExecOutcome.Unavailable(refused)
                    AdbHandshake.NotApproved -> ExecOutcome.Unavailable(AdbLinkState.NotApproved)
                }
            }
        } catch (failure: IOException) {
            // The read our own close ended is no failure of the connection, and no warning.
            currentCoroutineContext().ensureActive()
            failed("The adb connection failed", failure)
        } catch (failure: GeneralSecurityException) {
            failed("The key could not sign", failure)
        } catch (failure: ProviderException) {
            failed("The key could not sign", failure)
        }
    }

    companion object {
        const val REFRESH_AFTER_MILLIS = 2 * 24 * 60 * 60 * 1000L
        const val NOT_REMEMBERED_WITHIN_MILLIS = 6 * 24 * 60 * 60 * 1000L
        const val CHECK_COMMAND = "id"
        private const val SHELL_UID = "uid=2000("
        private const val TAG = "CueTvAdb"
    }
}

// Trap: a blocking read ignores the coroutine's cancellation, so the screen stopping would leave the
// connection — and the dialog it waits on — open for the full timeout. Closing the channel from
// beside it ends the read at once. The closer starts undispatched, already inside its try: started
// the usual way, a cancellation before its dispatch would drop it with its finally unrun.
internal suspend fun <T> AdbChannel.closingOnCancel(io: CoroutineDispatcher, block: (AdbChannel) -> T): T =
    coroutineScope {
        val closer = launch(io, start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                close()
            }
        }
        try {
            withContext(io) { block(this@closingOnCancel) }
        } finally {
            closer.cancel()
            withContext(NonCancellable + io) { close() }
        }
    }

private fun AdbKey.fingerprint(): String = adbFingerprint(adbPublicKeyBlob(publicKey))

// An unreadable store counts as no connection yet; one that cannot be written leaves the clock where
// it was, and at worst a refresh comes early.
private suspend fun AdbLinkMemory.connectedAtOrNull(warn: (String) -> Unit): Long? = try {
    adbConnectedAt()
} catch (failure: IOException) {
    null.also { warn("The last connection could not be read (${failure::class.java.simpleName})") }
}

private suspend fun AdbLinkMemory.recordOrWarn(atMillis: Long, warn: (String) -> Unit) {
    try {
        recordAdbConnected(atMillis)
    } catch (failure: IOException) {
        warn("The connection could not be recorded (${failure::class.java.simpleName})")
    }
}

// The time of a key that is gone: one left behind only makes a new key's refusal read as a lapse.
private suspend fun AdbLinkMemory.forgetOrWarn(warn: (String) -> Unit) {
    try {
        forgetAdbConnected()
    } catch (failure: IOException) {
        warn("The last connection could not be forgotten (${failure::class.java.simpleName})")
    }
}

private sealed interface KeyLookup {
    data class Found(val key: AdbKey) : KeyLookup

    data object None : KeyLookup

    data object Broken : KeyLookup
}

private fun AdbKeySource.lookUp(create: Boolean, warn: (String) -> Unit): KeyLookup =
    keystoreOrWarn(warn) { key(create)?.let(KeyLookup::Found) ?: KeyLookup.None } ?: KeyLookup.Broken

private fun AdbKeySource.deleteOrWarn(warn: (String) -> Unit): Boolean = keystoreOrWarn(warn) { delete() } == true

private inline fun <T : Any> keystoreOrWarn(warn: (String) -> Unit, block: () -> T): T? = try {
    block()
} catch (failure: GeneralSecurityException) {
    null.also { warn("The adb key is unavailable (${failure::class.java.simpleName})") }
} catch (failure: ProviderException) {
    null.also { warn("The adb key is unavailable (${failure::class.java.simpleName})") }
} catch (failure: IOException) {
    null.also { warn("The Keystore is unavailable (${failure::class.java.simpleName})") }
}

fun usbDebuggingOn(resolver: ContentResolver): Boolean =
    Settings.Global.getInt(resolver, Settings.Global.ADB_ENABLED, 0) == 1

// The TV's own adbd, on the port `adb tcpip` and the TVs that keep network debugging open listen on.
class LoopbackAdbDialer(private val port: Int = PORT, private val connectMillis: Int = CONNECT_MILLIS) : AdbDialer {
    override fun dial(): AdbChannel {
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(InetAddress.getByAddress(LOOPBACK), port), connectMillis)
            socket.tcpNoDelay = true
        } catch (failure: IOException) {
            socket.close()
            throw failure
        }
        return SocketChannel(socket)
    }

    private class SocketChannel(private val socket: Socket) : AdbChannel {
        override val input = socket.getInputStream().buffered()
        override val output = socket.getOutputStream()

        override fun setReadTimeout(millis: Int) {
            socket.soTimeout = millis
        }

        // FIN first: adbd then reads the end of the connection rather than a reset.
        override fun close() {
            try {
                socket.shutdownOutput()
            } catch (_: IOException) {
                // Closed already, or never connected; close() below is all that is left.
            }
            socket.close()
        }
    }

    private companion object {
        const val PORT = 5555
        const val CONNECT_MILLIS = 3_000
        val LOOPBACK = byteArrayOf(127, 0, 0, 1)
    }
}
