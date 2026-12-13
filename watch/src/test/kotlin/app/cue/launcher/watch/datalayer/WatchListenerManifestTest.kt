package app.cue.launcher.watch.datalayer

import app.cue.launcher.wearcontract.WearCapabilities
import app.cue.launcher.wearcontract.WearPaths
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class WatchListenerManifestTest {

    private val document by lazy {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, MANIFEST).isFile }
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        factory.newDocumentBuilder().parse(File(root, MANIFEST))
    }

    private val service: Element by lazy {
        val nodes = document.getElementsByTagName("service")
        (0 until nodes.length).map { nodes.item(it) as Element }
            .single { it.android("name") == ".datalayer.${WatchListenerService::class.java.simpleName}" }
    }

    private fun Element.android(name: String): String = getAttributeNS(ANDROID, name)

    private fun Element.children(tag: String): List<Element> {
        val nodes = getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    @Test
    fun `Play services wakes the watch only for the phone's hello, its content and its app's capability`() {
        val filters = service.children("intent-filter").associate { filter ->
            filter.children("action").single().android("name") to filter.children("data")
        }

        assertEquals(setOf(REQUEST_RECEIVED, DATA_CHANGED, CAPABILITY_CHANGED), filters.keys)
        filters.values.flatten().forEach { entry ->
            assertEquals("wear", entry.android("scheme"))
            listOf("pathPrefix", "pathPattern", "pathAdvancedPattern").forEach { attribute ->
                assertEquals("", entry.android(attribute)) { "$attribute would wake the watch for paths it ignores" }
            }
        }
        assertEquals(listOf(WearPaths.HELLO), filters.getValue(REQUEST_RECEIVED).map { it.android("path") })
        assertEquals(listOf(WearPaths.CONTENT), filters.getValue(DATA_CHANGED).map { it.android("path") })
        assertEquals(
            listOf("/${WearCapabilities.PHONE}"),
            filters.getValue(CAPABILITY_CHANGED).map { it.android("path") },
        )
    }

    private companion object {
        const val MANIFEST = "watch/src/main/AndroidManifest.xml"
        const val ANDROID = "http://schemas.android.com/apk/res/android"
        const val REQUEST_RECEIVED = "com.google.android.gms.wearable.REQUEST_RECEIVED"
        const val DATA_CHANGED = "com.google.android.gms.wearable.DATA_CHANGED"
        const val CAPABILITY_CHANGED = "com.google.android.gms.wearable.CAPABILITY_CHANGED"
    }
}
