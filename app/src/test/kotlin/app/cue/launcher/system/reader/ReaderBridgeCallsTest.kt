package app.cue.launcher.system.reader

import android.os.DeadObjectException
import app.cue.launcher.data.reader.ReaderConfig
import app.cue.launcher.data.reader.ReaderFeedConfig
import app.cue.launcher.data.reader.ReaderLog
import app.cue.launcher.data.reader.ReaderTabConfig
import app.cue.launcher.data.reader.backup.ReaderTransfer
import app.cue.launcher.system.ConfigRestore
import app.cue.launcher.system.ReaderBackupLink
import app.cue.launcher.system.ReaderExport
import app.cue.launcher.system.ReaderRestore
import app.cue.launcher.system.restoreInOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds

// The launcher's calls into the reader's process: whatever the reader does, the caller gets an answer
// or null, in time, and the client is closed.
class ReaderBridgeCallsTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val warnings = mutableListOf<Throwable>()

    private val log = ReaderLog { _, error -> synchronized(warnings) { warnings += error } }

    private var closed = 0

    @TempDir
    lateinit var root: File

    private val dir: File get() = File(root, "reader-transfer")

    private val reader = ReaderConfig(
        enabled = true,
        feeds = listOf(ReaderFeedConfig("https://a.example/feed")),
        tabs = listOf(ReaderTabConfig("https://example.com/")),
    )

    @AfterEach
    fun stop() = scope.cancel()

    @Test
    fun `the reader's answer comes back`() = runBlocking {
        val calls = calls { method, arg -> "$method:$arg" }

        assertEquals("replace:file.json", calls.call("replace", "file.json"))
        assertEquals(1, closed)
    }

    @Test
    fun `a reader that died is no answer, and the launcher goes on`() = runBlocking {
        val calls = calls { _, _ -> throw DeadObjectException() }

        assertNull(calls.call("replace", "file.json"))
        assertTrue(warnings.single() is DeadObjectException)
        assertEquals(2, closed)
    }

    @Test
    fun `a reader that was ending as it was reached is asked once more, through a new client`() = runBlocking {
        var asked = 0
        val calls = calls { method, _ -> if (++asked == 1) throw DeadObjectException() else method }

        assertEquals("export", calls.call("export"))
        assertTrue(warnings.isEmpty())
        assertEquals(2, closed)
    }

    @Test
    fun `a failure inside the reader's call is no answer`() = runBlocking {
        val calls = calls { _, _ -> throw IllegalStateException("database") }

        assertNull(calls.call("export"))
        assertEquals(1, closed)
    }

    @Test
    fun `a reader whose provider is not there is no answer`() = runBlocking {
        val calls = ReaderBridgeCalls(scope, TIMEOUT, log) { null }

        assertNull(calls.call("disable"))
        assertEquals(1, warnings.size)
    }

    @Test
    fun `a hung reader is waited for only so long`() = runBlocking {
        val release = CountDownLatch(1)
        val calls = calls { _, _ ->
            release.await(5, TimeUnit.SECONDS)
            "late"
        }

        val started = System.nanoTime()
        assertNull(calls.call("replace", "file.json"))
        val waited = (System.nanoTime() - started) / 1_000_000

        assertTrue(waited < 2_000) { "waited $waited ms" }
        release.countDown()
    }

    @Test
    fun `a provider that cannot be connected to is no answer`() = runBlocking {
        val calls = ReaderBridgeCalls(scope, TIMEOUT, log) { throw SecurityException("not ours") }

        assertEquals(BridgeAnswer.Failed, calls.answer("replace", "file.json"))
        assertTrue(warnings.single() is SecurityException)
    }

    @Test
    fun `a wait that ran out is told from a failure`() = runBlocking {
        val release = CountDownLatch(1)
        val calls = calls { _, _ ->
            release.await(5, TimeUnit.SECONDS)
            "late"
        }

        assertEquals(BridgeAnswer.TimedOut, calls.answer("replace", "file.json"))
        release.countDown()
    }

    @Test
    fun `the hand-over is decided by whether the file could still be withdrawn`() {
        val never: () -> Boolean = { error("only a wait that ran out withdraws") }

        assertTrue(handedOver(BridgeAnswer.Answered(ReaderBridge.DONE), never))
        assertFalse(handedOver(BridgeAnswer.Answered(null), never))
        assertFalse(handedOver(BridgeAnswer.Failed, never))
        assertFalse(handedOver(BridgeAnswer.TimedOut) { true })
        assertTrue(handedOver(BridgeAnswer.TimedOut) { false })
    }

    @Test
    fun `a reader that took the file and answers late has replaced, and the switch follows the file`() = runBlocking {
        val release = CountDownLatch(1)
        val taken = CopyOnWriteArrayList<ReaderConfig?>()
        val link = BridgeLink(
            calls { _, name ->
                taken += ReaderTransfer.take(dir, name)
                release.await(5, TimeUnit.SECONDS)
                ReaderBridge.DONE
            },
        )

        val restore = restoreInOrder(reader, link) { ConfigRestore(widgets = 0, skippedWidgets = 0) }

        assertEquals(ReaderRestore.DONE, restore.reader)
        assertTrue(link.enabled.value)
        assertEquals(listOf(reader), taken)
        release.countDown()
    }

    @Test
    fun `a reader that comes after the wait ran out finds nothing, and stays as it was`() = runBlocking {
        val release = CountDownLatch(1)
        val came = CountDownLatch(1)
        val taken = CopyOnWriteArrayList<ReaderConfig?>()
        val link = BridgeLink(
            calls { _, name ->
                release.await(5, TimeUnit.SECONDS)
                taken += ReaderTransfer.take(dir, name)
                came.countDown()
                null
            },
        )

        val restore = restoreInOrder(reader, link) { ConfigRestore(widgets = 0, skippedWidgets = 0) }
        release.countDown()
        assertTrue(came.await(5, TimeUnit.SECONDS))

        assertEquals(ReaderRestore.NOT_RESTORED, restore.reader)
        assertFalse(link.enabled.value)
        assertEquals(listOf<ReaderConfig?>(null), taken)
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `only a reader that ran is asked for its sources`() {
        assertEquals(ExportPlan.ABSENT, ReaderLink.exportPlan(enabled = false, everRan = false))
        assertEquals(ExportPlan.EMPTY, ReaderLink.exportPlan(enabled = true, everRan = false))
        assertEquals(ExportPlan.ASK, ReaderLink.exportPlan(enabled = false, everRan = true))
        assertEquals(ExportPlan.ASK, ReaderLink.exportPlan(enabled = true, everRan = true))
    }

    private fun calls(answer: (String, String?) -> String?) = ReaderBridgeCalls(scope, TIMEOUT, log) {
        object : ReaderBridgeCalls.Connection {
            override fun call(method: String, arg: String?): String? = answer(method, arg)

            override fun close() {
                closed++
            }
        }
    }

    // ReaderLink's replacing over a real transfer directory, its component a flag.
    private inner class BridgeLink(private val calls: ReaderBridgeCalls) : ReaderBackupLink {

        override val enabled = MutableStateFlow(false)

        override suspend fun export(): ReaderExport = ReaderExport.Absent

        override suspend fun replace(config: ReaderConfig): Boolean =
            replaceThroughFile(dir, config, log) { calls.answer(ReaderBridge.REPLACE, it) }

        override suspend fun enable() {
            enabled.value = true
        }

        override suspend fun disable() {
            enabled.value = false
        }
    }

    private companion object {
        val TIMEOUT = 300.milliseconds
    }
}
