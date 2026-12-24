package app.cue.launcher.system

import app.cue.launcher.data.reader.ReaderConfig
import app.cue.launcher.data.reader.ReaderFeedConfig
import app.cue.launcher.data.reader.ReaderTabConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// The backup's part of the reader, with ReaderLink stood in for: the reader goes before the home
// screen, and nothing that happens to it keeps the rest from being restored.
class ConfigBackupReaderTest {

    private val steps = mutableListOf<String>()

    private val reader = ReaderConfig(
        enabled = true,
        feeds = listOf(ReaderFeedConfig("https://a.example/feed", name = "A")),
        tabs = listOf(ReaderTabConfig("https://example.com/")),
    )

    private val rest: suspend () -> ConfigRestore = {
        steps += "launcher"
        ConfigRestore(widgets = 2, skippedWidgets = 1)
    }

    @Test
    fun `the reader is replaced and switched on before the home screen is laid out`() = runBlocking {
        val link = FakeLink(on = false)

        val restore = restoreInOrder(reader, link, rest)

        assertEquals(listOf("replace", "enable", "launcher"), steps)
        assertEquals(listOf(reader), link.replaced)
        assertEquals(ConfigRestore(widgets = 2, skippedWidgets = 1, reader = ReaderRestore.DONE), restore)
    }

    @Test
    fun `a file that switches the reader off takes the switching-off path`() = runBlocking {
        val restore = restoreInOrder(reader.copy(enabled = false), FakeLink(on = true), rest)

        assertEquals(listOf("replace", "disable", "launcher"), steps)
        assertEquals(ReaderRestore.DONE, restore.reader)
    }

    @Test
    fun `a file without enabled replaces the sources and tabs and leaves the switch alone`() = runBlocking {
        val on = FakeLink(on = true)
        val off = FakeLink(on = false)

        assertEquals(ReaderRestore.DONE, restoreInOrder(reader.copy(enabled = null), on, rest).reader)
        assertEquals(ReaderRestore.DONE, restoreInOrder(reader.copy(enabled = null), off, rest).reader)

        assertEquals(listOf("replace", "launcher", "replace", "launcher"), steps)
        assertTrue(on.enabled.value)
        assertFalse(off.enabled.value)
    }

    @Test
    fun `a switch that fails after the replacing says the sources and tabs were restored`() = runBlocking {
        val failing = FakeLink(on = false, switchFails = IllegalStateException("component"))

        val restore = restoreInOrder(reader, failing, rest)

        assertEquals(listOf("replace", "enable", "launcher"), steps)
        assertEquals(listOf(reader), failing.replaced)
        assertEquals(ReaderRestore.NOT_SWITCHED, restore.reader)
        assertEquals(2, restore.widgets)
    }

    @Test
    fun `a reader already as the file wants it is not switched again`() = runBlocking {
        restoreInOrder(reader, FakeLink(on = true), rest)
        restoreInOrder(reader.copy(enabled = false), FakeLink(on = false), rest)

        assertEquals(listOf("replace", "launcher", "replace", "launcher"), steps)
    }

    @Test
    fun `a file without the reader leaves it alone`() = runBlocking {
        val restore = restoreInOrder(null, FakeLink(on = true), rest)

        assertEquals(listOf("launcher"), steps)
        assertEquals(ReaderRestore.DONE, restore.reader)
    }

    @Test
    fun `a reader that does not take the file is left as it was, and the rest is restored`() = runBlocking {
        val restore = restoreInOrder(reader, FakeLink(on = false, replaces = false), rest)

        assertEquals(listOf("replace", "launcher"), steps)
        assertEquals(ReaderRestore.NOT_RESTORED, restore.reader)
        assertEquals(2, restore.widgets)
    }

    @Test
    fun `a reader that throws does not break the rest`() = runBlocking {
        val restore = restoreInOrder(reader, FakeLink(on = false, fails = IllegalStateException("gone")), rest)

        assertEquals(listOf("replace", "launcher"), steps)
        assertEquals(ReaderRestore.NOT_RESTORED, restore.reader)
    }

    @Test
    fun `an export that the import would refuse is left out and said so`() {
        val bad = reader.copy(tabs = listOf(ReaderTabConfig("http://example.com/")))

        val left = readerPartOf(ReaderExport.Done(bad))
        val failed = readerPartOf(ReaderExport.Failed)
        val absent = readerPartOf(ReaderExport.Absent)
        val done = readerPartOf(ReaderExport.Done(reader))

        assertNull(left.config)
        assertTrue(left.failed)
        assertNull(failed.config)
        assertTrue(failed.failed)
        assertNull(absent.config)
        assertFalse(absent.failed)
        assertEquals(reader, done.config)
        assertFalse(done.failed)
    }

    private inner class FakeLink(
        on: Boolean,
        private val replaces: Boolean = true,
        private val fails: RuntimeException? = null,
        private val switchFails: RuntimeException? = null,
    ) : ReaderBackupLink {

        val replaced = mutableListOf<ReaderConfig>()

        override val enabled = MutableStateFlow(on)

        override suspend fun export(): ReaderExport = ReaderExport.Absent

        override suspend fun replace(config: ReaderConfig): Boolean {
            steps += "replace"
            fails?.let { throw it }
            replaced += config
            return replaces
        }

        override suspend fun enable() {
            steps += "enable"
            switchFails?.let { throw it }
            enabled.value = true
        }

        override suspend fun disable() {
            steps += "disable"
            switchFails?.let { throw it }
            enabled.value = false
        }
    }
}
