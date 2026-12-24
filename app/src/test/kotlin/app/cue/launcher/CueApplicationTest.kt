package app.cue.launcher

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

// Application.onCreate runs in the reader's process too, where it must neither build the launcher's
// graph nor discard the unlocked vault's copies from under the launcher's process.
class CueApplicationTest {

    private val components: List<Element> by lazy {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val document = factory.newDocumentBuilder().parse(File(REPO_ROOT, MANIFEST))
        val application = document.getElementsByTagName("application").item(0) as Element
        val children = application.childNodes
        (0 until children.length).mapNotNull { children.item(it) as? Element }
    }

    @Test
    fun `the reader's process is told apart by its name, in a debug build too`() {
        assertTrue(isReaderProcess("app.cue.launcher:reader", "app.cue.launcher"))
        assertTrue(isReaderProcess("app.cue.launcher.debug:reader", "app.cue.launcher.debug"))
        assertFalse(isReaderProcess("app.cue.launcher", "app.cue.launcher"))
        assertFalse(isReaderProcess("app.cue.launcher.debug", "app.cue.launcher.debug"))
        assertFalse(isReaderProcess("app.cue.launcher:reader", "app.cue.launcher.debug"))
    }

    @Test
    fun `the reader's activity and provider run in the process onCreate recognises, nothing else does`() {
        val processes = components.associate {
            it.getAttributeNS(ANDROID, "name") to it.getAttributeNS(ANDROID, "process")
        }

        assertEquals(READER_PROCESS_SUFFIX, processes.getValue(".feature.reader.ReaderActivity"))
        assertEquals(READER_PROCESS_SUFFIX, processes.getValue(".system.reader.ReaderConfigProvider"))
        val elsewhere = processes.filterValues { it.isNotEmpty() }.keys -
            setOf(".feature.reader.ReaderActivity", ".system.reader.ReaderConfigProvider")
        assertTrue(elsewhere.isEmpty()) { "components in another process: $elsewhere" }
    }

    @Test
    fun `onCreate returns in the reader's process before the vault and the graph`() {
        val body = File(REPO_ROOT, SOURCE).readText().substringAfter("override fun onCreate()")
        val branch = body.indexOf("isReaderProcess(getProcessName(), packageName)) return")

        assertTrue(branch >= 0) { "onCreate no longer returns early in the reader's process" }
        assertTrue(branch < body.indexOf("discardSafeCopies(")) { "the vault's copies are discarded first" }
        assertTrue(branch < body.indexOf("createGraphFactory")) { "the graph is built first" }
    }

    private companion object {

        const val MANIFEST = "app/src/main/AndroidManifest.xml"

        const val SOURCE = "app/src/main/kotlin/app/cue/launcher/CueApplication.kt"

        const val ANDROID = "http://schemas.android.com/apk/res/android"

        val REPO_ROOT: File = generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "fixtures/scenarios").isDirectory }
    }
}
