package app.cue.launcher.tv.helper

import app.cue.launcher.tv.adb.AdbChannel
import app.cue.launcher.tv.adb.AdbLink
import app.cue.launcher.tv.adb.AdbLinkMemory
import app.cue.launcher.tv.adb.AdbLinkState
import app.cue.launcher.tv.adb.AdbMessage
import app.cue.launcher.tv.adb.AdbTimeouts
import app.cue.launcher.tv.adb.AdbVectors
import app.cue.launcher.tv.adb.FakeAdbKeys
import app.cue.launcher.tv.adb.FakeAdbd
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class HelperStartTest {

    @Test
    fun `a start runs the command by signature only and waits for the hello`() = runTest {
        val start = Start(hello = true)

        assertEquals(HelperStart.Started, start.starter.start())

        val open = start.adbd.sentOf(AdbMessage.OPEN).single().payload.decodeToString()
        assertEquals("exec:$COMMAND\u0000", open)
        assertTrue(start.adbd.sentOf(AdbMessage.AUTH, AdbMessage.AUTH_RSAPUBLICKEY).isEmpty())
        assertEquals(HelperState.Running, start.helper.state.value)
    }

    @Test
    fun `no hello within its time is a silent start, and the helper shows as stopped`() = runTest {
        val start = Start(hello = false)

        assertEquals(HelperStart.Silent, start.starter.start())

        assertEquals(HELLO_MILLIS, currentTime)
        assertEquals(HelperState.Stopped, start.helper.state.value)
    }

    @Test
    fun `without USB debugging nothing is run`() = runTest {
        val start = Start(hello = false, debuggingOff = true)

        assertEquals(HelperStart.NoLink(AdbLinkState.DebuggingOff), start.starter.start())

        assertEquals(HelperState.Stopped, start.helper.state.value)
    }

    @Test
    fun `a build that cannot name its command dials nothing`() = runTest {
        val start = Start(hello = false, command = null)

        assertEquals(HelperStart.NoLink(AdbLinkState.Failed), start.starter.start())

        assertFalse(start.dialled)
        assertEquals(HelperState.Stopped, start.helper.state.value)
    }

    @Test
    fun `the boot receiver is on only while YouTube is on in the main profile`() {
        assertTrue(bootReceiverEnabled(mainProfile = true, youtube = true))
        assertFalse(bootReceiverEnabled(mainProfile = true, youtube = false))
        assertFalse(bootReceiverEnabled(mainProfile = false, youtube = true))
    }

    @Test
    fun `after boot it retries with a growing wait for about 90 seconds while adbd is not there yet`() {
        val waits = generateSequence(0) { it + 1 }
            .map { bootRetryDelayMillis(it, HelperStart.NoLink(AdbLinkState.DebuggingOff)) }
            .takeWhile { it != null }
            .filterNotNull()
            .toList()

        assertEquals(waits.sorted(), waits)
        assertTrue(waits.sum() in 80_000L..100_000L) { "${waits.sum()} ms" }
        assertEquals(waits, (0 until waits.size).map { bootRetryDelayMillis(it, HelperStart.Silent) })
        assertEquals(waits.first(), bootRetryDelayMillis(0, HelperStart.NoLink(AdbLinkState.Failed)))
    }

    @Test
    fun `after boot it never retries what only the user can fix, nor what worked`() {
        listOf(
            HelperStart.Started,
            HelperStart.NoLink(AdbLinkState.NotApproved),
            HelperStart.NoLink(AdbLinkState.Expired),
        ).forEach { assertNull(bootRetryDelayMillis(0, it)) { "retried $it" } }
    }

    @Test
    fun `only the shell's hello of this very build is attached`() {
        val own = HelperIdentity(protocol = 1, versionCode = 100002, stamp = 5)

        assertEquals(HelloVerdict.Attach, helloVerdictOf(SHELL, own, own, binder = true))
        assertEquals(HelloVerdict.Replace, helloVerdictOf(SHELL, own, own.copy(stamp = 4), binder = true))
        assertEquals(HelloVerdict.Replace, helloVerdictOf(SHELL, own, own.copy(versionCode = 100001), binder = true))
        assertEquals(HelloVerdict.Replace, helloVerdictOf(SHELL, own, own.copy(protocol = 2), binder = true))
        assertTrue(helloVerdictOf(SHELL, own, own, binder = false) is HelloVerdict.Refuse)
        assertTrue(helloVerdictOf(SHELL, own, null, binder = true) is HelloVerdict.Refuse)
        assertTrue(helloVerdictOf(1_010_123, own, own, binder = true) is HelloVerdict.Refuse)
        assertTrue(helloVerdictOf(0, own, own, binder = true) is HelloVerdict.Refuse)
    }

    private class Start(hello: Boolean, debuggingOff: Boolean = false, command: String? = COMMAND) {
        val adbd = FakeAdbd(trusted = AdbVectors.publicKey)
        val helper = FakeHelper()
        var dialled = false
        private val adb = AdbLink(
            dialer = { dial(debuggingOff) },
            debuggingOn = { true },
            keys = FakeAdbKeys(),
            keyName = { "cue@test" },
            memory = object : AdbLinkMemory {
                override suspend fun adbConnectedAt(): Long? = 1L

                override suspend fun recordAdbConnected(atMillis: Long) = Unit

                override suspend fun forgetAdbConnected() = Unit
            },
            clock = { 1L },
            io = Dispatchers.Unconfined,
            timeouts = AdbTimeouts(authMillis = 10, approvalMillis = 60, execMillis = 30),
            warn = {},
        )
        val starter = HelperStarter(adb, helper, { command.also { if (hello) helper.answer() } }, HELLO_MILLIS)

        private fun dial(off: Boolean): AdbChannel {
            dialled = true
            if (off) throw IOException("Connection refused")
            return adbd
        }
    }

    private companion object {
        const val COMMAND = "start-the-helper"
        const val HELLO_MILLIS = 5_000L
        const val SHELL = 2000
    }
}
