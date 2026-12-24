package app.cue.launcher.data.reader.backup

import app.cue.launcher.data.reader.ReaderConfig
import app.cue.launcher.data.reader.ReaderFeedConfig
import app.cue.launcher.data.reader.ReaderTabConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

// The file the backup's sources and tabs cross the two processes in.
class ReaderTransferTest {

    @TempDir
    lateinit var root: File

    private val dir: File get() = File(root, "reader-transfer")

    private val config = ReaderConfig(
        enabled = true,
        feeds = listOf(ReaderFeedConfig("https://a.example/feed", title = "A & \"B\"", name = "Mine")),
        tabs = listOf(ReaderTabConfig("https://example.com/"), ReaderTabConfig("https://scores.example/", "Scores")),
    )

    @Test
    fun `a transfer file is read once and is gone afterwards`() {
        val name = ReaderTransfer.write(dir, config)

        assertEquals(config, ReaderTransfer.take(dir, name))
        assertFalse(File(dir, name).exists())
        assertNull(ReaderTransfer.take(dir, name))
    }

    @Test
    fun `a tab's own name crosses with it, and a tab without one stays without`() {
        val taken = ReaderTransfer.take(dir, ReaderTransfer.write(dir, config))!!

        assertEquals(listOf(null, "Scores"), taken.tabs.map { it.name })
    }

    @Test
    fun `only a bare name of the transfer's own shape is taken`() {
        val outside = File(root, "secret.json").apply { writeText(ReaderTransfer.encode(config)) }
        val name = ReaderTransfer.write(dir, config)
        val refused = listOf(
            null,
            "",
            "../secret.json",
            outside.absolutePath,
            "sub/$name",
            "./$name",
            "$name/",
            name.uppercase(),
            "secret.json",
        )

        refused.forEach { assertNull(ReaderTransfer.take(dir, it)) { "took $it" } }
        assertTrue(outside.exists())
        assertTrue(File(dir, name).exists())
    }

    @Test
    fun `a file that is not the reader's part reads as nothing and still goes`() {
        val name = ReaderTransfer.write(dir, config)
        File(dir, name).writeText("{ not json")

        assertNull(ReaderTransfer.take(dir, name))
        assertFalse(File(dir, name).exists())
    }

    @Test
    fun `a file withdrawn before the reader came is never taken`() {
        val name = ReaderTransfer.write(dir, config)

        assertTrue(ReaderTransfer.withdraw(dir, name))
        assertNull(ReaderTransfer.take(dir, name))
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `a file the reader took cannot be withdrawn any more`() {
        val name = ReaderTransfer.write(dir, config)

        assertEquals(config, ReaderTransfer.take(dir, name))
        assertFalse(ReaderTransfer.withdraw(dir, name))
    }

    @Test
    fun `a file the reader is still reading under its taken name cannot be withdrawn`() {
        val name = ReaderTransfer.write(dir, config)
        assertTrue(File(dir, name).renameTo(File(dir, "$name.taken")))

        assertFalse(ReaderTransfer.withdraw(dir, name))
        ReaderTransfer.delete(dir, name)
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `a file over 16 MB is refused, and still goes`() {
        val name = ReaderTransfer.write(dir, config)
        File(dir, name).writeText(" ".repeat((ReaderTransfer.MAX_BYTES + 1).toInt()) + ReaderTransfer.encode(config))

        assertNull(ReaderTransfer.take(dir, name))
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `what earlier calls left is cleaned, a taken file too, and a name is never reused`() {
        val names = (1..3).map { ReaderTransfer.write(dir, config) }
        File(dir, "${names.first()}.taken").writeText("{}")

        assertEquals(3, names.toSet().size)
        ReaderTransfer.clean(dir, now = System.currentTimeMillis() + 2 * MINUTE)

        assertTrue(dir.listFiles().orEmpty().isEmpty())
        ReaderTransfer.clean(File(root, "missing"))
    }

    @Test
    fun `a file taken within the last minute stays, since a late reader may still be reading it`() {
        val now = System.currentTimeMillis()
        val old = ReaderTransfer.write(dir, config)
        File(dir, old).setLastModified(now - 2 * MINUTE)
        val taken = File(dir, "${ReaderTransfer.write(dir, config)}.taken")
        File(dir, taken.name.removeSuffix(".taken")).renameTo(taken)
        taken.setLastModified(now - MINUTE / 2)

        ReaderTransfer.clean(dir, now)

        assertEquals(listOf(taken.name), dir.list().orEmpty().toList())
    }

    private companion object {
        const val MINUTE = 60_000L
    }
}
