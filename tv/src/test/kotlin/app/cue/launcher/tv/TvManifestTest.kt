package app.cue.launcher.tv

import app.cue.launcher.tv.continuewatching.XmlText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

// The manifest merger takes what a library declares unless this manifest removes it, so these entries
// are the whole guarantee that nothing starts with the process and that the listener stays the
// screen's own. verifyDebugMergedManifest checks what the merge then adds.
class TvManifestTest {

    private val elements: List<Element> by lazy {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val document = factory.newDocumentBuilder().parse(File(XmlText.MODULE_ROOT, "src/main/AndroidManifest.xml"))
        val all = document.getElementsByTagName("*")
        (0 until all.length).map { all.item(it) as Element }
    }

    private fun Element.attr(name: String): String = getAttributeNS(ANDROID, name)

    private fun named(name: String): Element = elements.single { it.attr("name") == name }

    @Test
    fun `the startup initializers that would start work at process start are removed`() {
        listOf(WORK_MANAGER, OKHTTP, EMOJI).forEach { initializer ->
            assertEquals("remove", named(initializer).getAttributeNS(TOOLS, "node")) {
                "$initializer must be declared with tools:node=\"remove\""
            }
        }
    }

    @Test
    fun `the listener is the system's to bind, and only on request`() {
        val listener = named(".notifications.TvNotificationListener")

        assertEquals("true", listener.attr("exported"))
        assertEquals("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE", listener.attr("permission"))
        val autobind = elements.single {
            it.attr("name") == "android.service.notification.default_autobind_listenerservice"
        }
        assertEquals("false", autobind.attr("value"))
    }

    @Test
    fun `only the home screen and the listener are exported`() {
        val exported = elements.filter { it.attr("exported") == "true" }.map { it.attr("name") }

        assertEquals(listOf(".HomeActivity", ".notifications.TvNotificationListener"), exported)
    }

    @Test
    fun `nothing of its own listens for boot`() {
        val actions = elements.filter { it.tagName == "action" }.map { it.attr("name") }

        assertTrue(actions.none { it.endsWith("BOOT_COMPLETED") }) { "a component of the launcher listens for boot" }
    }

    private companion object {

        const val ANDROID = "http://schemas.android.com/apk/res/android"

        const val TOOLS = "http://schemas.android.com/tools"

        const val WORK_MANAGER = "androidx.work.WorkManagerInitializer"

        const val OKHTTP = "okhttp3.internal.platform.PlatformInitializer"

        const val EMOJI = "androidx.emoji2.text.EmojiCompatInitializer"
    }
}
