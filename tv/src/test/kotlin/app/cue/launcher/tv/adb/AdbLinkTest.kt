package app.cue.launcher.tv.adb

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException
import java.net.ConnectException
import java.security.KeyStoreException
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext

@OptIn(ExperimentalCoroutinesApi::class)
class AdbLinkTest {

    @Test
    fun `nothing on the port is USB debugging switched off`() = runTest {
        val link = Link(dial = { throw ConnectException("Connection refused") })

        assertEquals(AdbLinkState.DebuggingOff, link.adb.check())
        assertEquals(AdbLinkState.DebuggingOff, link.adb.state.value)
        assertNull(link.memory.at)
    }

    @Test
    fun `with USB debugging off nothing is dialled, whatever listens on the port`() = runTest {
        val link = Link(FakeAdbd(trusted = AdbVectors.publicKey), connectedAt = NOW - 3 * DAY)
        link.debuggingOn = false

        assertEquals(AdbLinkState.DebuggingOff, link.adb.check())
        assertEquals(AdbLinkState.DebuggingOff, link.adb.approve())
        assertEquals(AdbLinkState.DebuggingOff, link.adb.refreshIfStale())
        assertEquals(ExecOutcome.Unavailable(AdbLinkState.DebuggingOff), link.adb.exec("echo ok"))
        assertTrue(link.daemons.isEmpty())
        assertEquals(NOW - 3 * DAY, link.memory.at)
        assertTrue(link.warnings.isEmpty())

        link.debuggingOn = true
        assertEquals(AdbLinkState.Ready, link.adb.check())
        assertEquals(NOW, link.memory.at)
    }

    @Test
    fun `a known key reaches the shell, is ready and remembers when`() = runTest {
        val link = Link(FakeAdbd(trusted = AdbVectors.publicKey))

        assertEquals(AdbLinkState.Ready, link.adb.check())
        assertEquals(NOW, link.memory.at)
        val open = link.daemons.single().sentOf(AdbMessage.OPEN).single()
        assertEquals("exec:id\u0000", open.payload.toString(Charsets.UTF_8))
        assertTrue(link.daemons.single().closed)
    }

    @Test
    fun `a check never offers the key, and a refused one that worked a week ago has expired`() = runTest {
        val link = Link(FakeAdbd(trusted = null, approves = true), connectedAt = NOW - 7 * DAY)

        assertEquals(AdbLinkState.Expired, link.adb.check())
        assertTrue(link.daemons.single().sentOf(AdbMessage.AUTH, AdbMessage.AUTH_RSAPUBLICKEY).isEmpty())
        assertTrue(link.daemons.single().closed)
    }

    @Test
    fun `a key refused days after it worked was allowed once, without Always allow`() = runTest {
        val link = Link(FakeAdbd(trusted = null), connectedAt = NOW - 5 * DAY)

        assertEquals(AdbLinkState.NotRemembered, link.adb.check())
    }

    @Test
    fun `a refusal just under six days after the last connection is not remembered, at six it has expired`() =
        runTest {
            val within = NOW - AdbLink.NOT_REMEMBERED_WITHIN_MILLIS + 1
            assertEquals(AdbLinkState.NotRemembered, Link(FakeAdbd(trusted = null), connectedAt = within).adb.check())

            val atSix = NOW - AdbLink.NOT_REMEMBERED_WITHIN_MILLIS
            assertEquals(AdbLinkState.Expired, Link(FakeAdbd(trusted = null), connectedAt = atSix).adb.check())
        }

    @Test
    fun `a refused key that never worked was never approved`() = runTest {
        val link = Link(FakeAdbd(trusted = null))

        assertEquals(AdbLinkState.NotApproved, link.adb.check())
    }

    @Test
    fun `approve offers the key, waits on the dialog with its fingerprint, then is ready`() = runTest {
        val adbd = FakeAdbd(trusted = null, approves = true)
        val link = Link(adbd)
        var waiting: AdbLinkState? = null
        adbd.onWait = { waiting = link.adb.state.value }

        assertEquals(AdbLinkState.Ready, link.adb.approve())

        assertEquals(AdbLinkState.AwaitingApproval(AdbVectors.fingerprint), waiting)
        val offered = adbd.sentOf(AdbMessage.AUTH, AdbMessage.AUTH_RSAPUBLICKEY).single().payload
        assertTrue(offered.toString(Charsets.US_ASCII).endsWith(" cue@test\u0000"))
        assertEquals(NOW, link.memory.at)
    }

    @Test
    fun `a dialog not confirmed leaves the link not approved`() = runTest {
        val link = Link(FakeAdbd(trusted = null, approves = false))

        assertEquals(AdbLinkState.NotApproved, link.adb.approve())
        assertNull(link.memory.at)
    }

    @Test
    fun `approve with a key already trusted shows no dialog`() = runTest {
        val link = Link(FakeAdbd(trusted = AdbVectors.publicKey))

        assertEquals(AdbLinkState.Ready, link.adb.approve())
        assertTrue(link.daemons.single().sentOf(AdbMessage.AUTH, AdbMessage.AUTH_RSAPUBLICKEY).isEmpty())
    }

    @Test
    fun `a check that does not come back as the shell user is a failure`() = runTest {
        val link = Link(FakeAdbd(trusted = AdbVectors.publicKey, prints = listOf("uid=0(root)\n")))

        assertEquals(AdbLinkState.Failed, link.adb.check())
        assertEquals(AdbLinkState.Failed, link.adb.state.value)
    }

    @Test
    fun `a Keystore that cannot make the key fails without dialling`() = runTest {
        val link = Link(FakeAdbd(trusted = AdbVectors.publicKey), keys = FakeAdbKeys(failure = KeyStoreException("no")))

        assertEquals(AdbLinkState.Failed, link.adb.check())
        assertNull(link.adb.fingerprint())
        assertTrue(link.daemons.isEmpty())
    }

    @Test
    fun `the fingerprint is the dialog's`() = runTest {
        assertEquals(AdbVectors.fingerprint, Link().adb.fingerprint())
    }

    @Test
    fun `without a key nothing automatic makes one or dials, and only approve offers a new one`() = runTest {
        val keys = FakeAdbKeys(present = false)
        val link = Link(FakeAdbd(trusted = null, approves = true), keys = keys, connectedAt = null)

        assertEquals(AdbLinkState.NotApproved, link.adb.check())
        assertEquals(AdbLinkState.NotApproved, link.adb.refreshIfStale())
        assertEquals(ExecOutcome.Unavailable(AdbLinkState.NotApproved), link.adb.exec("echo ok"))
        assertTrue(link.daemons.isEmpty())
        assertEquals(0, keys.created)

        assertEquals(AdbLinkState.Ready, link.adb.approve())
        assertEquals(1, keys.created)
        assertEquals(1, link.daemons.single().sentOf(AdbMessage.AUTH, AdbMessage.AUTH_RSAPUBLICKEY).size)
    }

    @Test
    fun `forgetting the key deletes it with the time it last got through`() = runTest {
        val keys = FakeAdbKeys()
        val link = Link(FakeAdbd(trusted = AdbVectors.publicKey), keys = keys)
        assertEquals(AdbLinkState.Ready, link.adb.check())

        assertTrue(link.adb.forgetKey { true })

        assertEquals(1, keys.deleted)
        assertNull(link.memory.at)
        assertEquals(AdbLinkState.Unknown, link.adb.state.value)
    }

    @Test
    fun `a key still needed, or one the Keystore cannot delete, stays with its time`() = runTest {
        val kept = Link(keys = FakeAdbKeys(), connectedAt = NOW - DAY)
        assertFalse(kept.adb.forgetKey { false })
        assertEquals(NOW - DAY, kept.memory.at)

        val broken = Link(keys = FakeAdbKeys(failure = KeyStoreException("no")), connectedAt = NOW - DAY)
        assertFalse(broken.adb.forgetKey { true })
        assertEquals(NOW - DAY, broken.memory.at)
        assertEquals(1, broken.warnings.size)
    }

    @Test
    fun `with no key to delete nothing is forgotten`() = runTest {
        val keys = FakeAdbKeys(present = false)
        val link = Link(keys = keys, connectedAt = NOW - DAY)
        assertEquals(AdbLinkState.NotApproved, link.adb.check())

        assertFalse(link.adb.forgetKey { true })

        assertEquals(0, keys.deleted)
        assertEquals(NOW - DAY, link.memory.at)
        assertEquals(AdbLinkState.NotApproved, link.adb.state.value)
        assertTrue(link.warnings.isEmpty())
    }

    @Test
    fun `a fingerprint asked while the key is being forgotten is the new key's`() = runTest {
        val keys = FakeAdbKeys()
        val link = Link(keys = keys)
        val decided = CompletableDeferred<Boolean>()

        val forgetting = async { link.adb.forgetKey { decided.await() } }
        runCurrent()
        val fingerprint = async { link.adb.fingerprint() }
        runCurrent()
        assertFalse(fingerprint.isCompleted, "The lookup waits for the deletion decided meanwhile")

        decided.complete(true)

        assertTrue(forgetting.await())
        assertEquals(AdbVectors.fingerprint, fingerprint.await())
        assertEquals(1, keys.deleted)
        assertEquals(1, keys.created)
        assertTrue(keys.present)
    }

    @Test
    fun `the key is forgotten only once the attempt under way has ended`() = runTest {
        val adbd = FakeAdbd(trusted = null, approves = false).apply { blocksWhenIdle = true }
        val keys = FakeAdbKeys()
        val link = Link(adbd, keys = keys, io = Dispatchers.IO)

        val approving = launch { link.adb.approve() }
        withContext(Dispatchers.Default) {
            withTimeout(5_000) { link.adb.state.first { it is AdbLinkState.AwaitingApproval } }
        }
        var asked = false
        val forgetting = launch { link.adb.forgetKey { true.also { asked = true } } }
        withContext(Dispatchers.Default) { delay(100) }
        assertFalse(asked)
        assertTrue(keys.present)

        approving.cancelAndJoin()
        forgetting.join()

        assertTrue(asked)
        assertFalse(keys.present)
    }

    @Test
    fun `a connection under two days old is not refreshed`() = runTest {
        val link = Link(FakeAdbd(trusted = AdbVectors.publicKey), connectedAt = NOW - AdbLink.REFRESH_AFTER_MILLIS + 1)

        assertNull(link.adb.refreshIfStale())
        assertTrue(link.daemons.isEmpty())
        assertEquals(AdbLinkState.Unknown, link.adb.state.value)
    }

    @Test
    fun `one two days old is refreshed by signature, which moves the time on`() = runTest {
        val link = Link(FakeAdbd(trusted = AdbVectors.publicKey), connectedAt = NOW - AdbLink.REFRESH_AFTER_MILLIS)

        assertEquals(AdbLinkState.Ready, link.adb.refreshIfStale())
        assertEquals(NOW, link.memory.at)
    }

    @Test
    fun `a refresh never offers the key, even when the signature is refused`() = runTest {
        val longAgo = NOW - 10 * AdbLink.REFRESH_AFTER_MILLIS
        val link = Link(FakeAdbd(trusted = null, approves = true), connectedAt = longAgo)

        assertEquals(AdbLinkState.Expired, link.adb.refreshIfStale())
        assertTrue(link.daemons.single().sentOf(AdbMessage.AUTH, AdbMessage.AUTH_RSAPUBLICKEY).isEmpty())
    }

    @Test
    fun `a clock set back makes the last connection stale rather than one from the future`() = runTest {
        val link = Link(FakeAdbd(trusted = AdbVectors.publicKey), connectedAt = NOW + 60_000)

        assertEquals(AdbLinkState.Ready, link.adb.refreshIfStale())
    }

    @Test
    fun `exec runs the command and hands back its output`() = runTest {
        val link = Link(FakeAdbd(trusted = AdbVectors.publicKey, prints = listOf("ok\n")))

        assertEquals(ExecOutcome.Done("ok\n"), link.adb.exec("echo ok"))
    }

    @Test
    fun `exec signs only, and says why it could not run`() = runTest {
        val link = Link(FakeAdbd(trusted = null, approves = true), connectedAt = NOW - 1000)

        assertEquals(ExecOutcome.Unavailable(AdbLinkState.NotRemembered), link.adb.exec("echo ok"))
        assertTrue(link.daemons.single().sentOf(AdbMessage.AUTH, AdbMessage.AUTH_RSAPUBLICKEY).isEmpty())
    }

    @Test
    fun `the screen stopping while the dialog waits closes the connection and forgets the wait`() = runTest {
        val adbd = FakeAdbd(trusted = null, approves = false).apply { blocksWhenIdle = true }
        val link = Link(adbd, io = Dispatchers.IO)

        val approving = launch { link.adb.approve() }
        withContext(Dispatchers.Default) {
            withTimeout(5_000) { link.adb.state.first { it is AdbLinkState.AwaitingApproval } }
        }
        approving.cancelAndJoin()

        assertTrue(adbd.closed)
        assertEquals(AdbLinkState.Unknown, link.adb.state.value)
        assertNull(link.memory.at)
        assertTrue(link.warnings.isEmpty(), "Our own close is no failure: ${link.warnings}")
    }

    @Test
    fun `a store that cannot be read or written does not stop a connection that works`() = runTest {
        val link = Link(FakeAdbd(trusted = AdbVectors.publicKey), FakeAdbd(trusted = null))
        link.memory.broken = true

        assertEquals(AdbLinkState.Ready, link.adb.refreshIfStale())
        assertEquals(AdbLinkState.NotApproved, link.adb.check())
        assertEquals(4, link.warnings.size)
    }

    @Test
    fun `a cancellation before the closer is dispatched still ends the blocking read`() = runBlocking {
        val adbd = FakeAdbd().apply { blocksWhenIdle = true }
        val reading = CountDownLatch(1)
        adbd.onWait = { reading.countDown() }
        val pool = Executors.newCachedThreadPool()
        val io = HoldingFirst(pool.asCoroutineDispatcher())
        try {
            val session = launch(Dispatchers.Default) { adbd.closingOnCancel(io) { it.input.read() } }
            withTimeout(5_000) { while (!io.holding) yield() }
            // Started the usual way the closer is what is held, and the read under way.
            withContext(Dispatchers.IO) { reading.await(200, TimeUnit.MILLISECONDS) }
            session.cancel()
            io.release()

            withTimeout(5_000) { session.join() }
            assertTrue(adbd.closed)
        } finally {
            adbd.close()
            io.release()
            pool.shutdownNow()
        }
    }

    // Runs everything on the pool but the first task it is given, which waits for release().
    private class HoldingFirst(private val pool: CoroutineDispatcher) : CoroutineDispatcher() {
        private var held: Pair<CoroutineContext, Runnable>? = null
        private var first = true

        @Volatile
        var holding = false
            private set

        @Synchronized
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            if (first) {
                first = false
                held = context to block
                holding = true
            } else {
                pool.dispatch(context, block)
            }
        }

        @Synchronized
        fun release() {
            held?.let { (context, block) -> pool.dispatch(context, block) }
            held = null
        }
    }

    private class Memory(var at: Long?) : AdbLinkMemory {
        var broken = false

        override suspend fun adbConnectedAt(): Long? = if (broken) throw IOException("Unreadable") else at

        override suspend fun recordAdbConnected(atMillis: Long) {
            if (broken) throw IOException("Disk full")
            at = atMillis
        }

        override suspend fun forgetAdbConnected() {
            if (broken) throw IOException("Disk full")
            at = null
        }
    }

    private class Link(
        vararg daemons: FakeAdbd,
        connectedAt: Long? = null,
        keys: AdbKeySource = FakeAdbKeys(),
        dial: (() -> AdbChannel)? = null,
        io: CoroutineDispatcher = Dispatchers.Unconfined,
    ) {
        private val queue = ArrayDeque(daemons.toList())
        val daemons = ArrayList<FakeAdbd>()
        val memory = Memory(connectedAt)
        val warnings: MutableList<String> = Collections.synchronizedList(ArrayList())
        var debuggingOn = true
        val adb = AdbLink(
            dialer = { dial?.invoke() ?: queue.removeFirst().also { this.daemons += it } },
            debuggingOn = { debuggingOn },
            keys = keys,
            keyName = { "cue@test" },
            memory = memory,
            clock = { NOW },
            io = io,
            timeouts = AdbTimeouts(authMillis = 10, approvalMillis = 60, execMillis = 30),
            warn = { warnings += it },
        )
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
        const val DAY = 24 * 60 * 60 * 1000L
    }
}
