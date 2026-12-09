package app.cue.launcher.tv

import app.cue.launcher.tv.continuewatching.XmlText
import org.junit.jupiter.api.Assertions.assertEquals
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
    fun `only the home screen, the listener, the home service and the helper's provider are exported`() {
        val exported = elements.filter { it.attr("exported") == "true" }.map { it.attr("name") }

        val expected = listOf(
            ".HomeActivity",
            ".notifications.TvNotificationListener",
            ".homeservice.CueHomeService",
            ".helper.HelperProvider",
        )
        assertEquals(expected.sorted(), exported.sorted())
    }

    @Test
    fun `the home service is the system's to bind, and asks for no window content`() {
        val service = named(".homeservice.CueHomeService")
        assertEquals("android.permission.BIND_ACCESSIBILITY_SERVICE", service.attr("permission"))
        val config = elements.single { it.attr("name") == "android.accessibilityservice" }.attr("resource")
        assertEquals("@xml/cue_home_service", config)

        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val xml = factory.newDocumentBuilder().parse(File(XmlText.MODULE_ROOT, "src/main/res/xml/cue_home_service.xml"))
        val declared = xml.documentElement
        assertEquals("false", declared.attr("isAccessibilityTool"))
        assertEquals("false", declared.attr("canRetrieveWindowContent"))
        assertEquals("typeWindowStateChanged", declared.attr("accessibilityEventTypes"))
        assertEquals("flagRequestFilterKeyEvents", declared.attr("accessibilityFlags"))
        assertEquals("true", declared.attr("canRequestFilterKeyEvents"))
        assertEquals("@string/tv_home_service_description", declared.attr("description"))
    }

    @Test
    fun `the helper's provider is the shell's alone, under the launcher's own authority`() {
        val provider = named(".helper.HelperProvider")

        assertEquals("android.permission.DUMP", provider.attr("permission"))
        assertEquals("", provider.attr("readPermission") + provider.attr("writePermission"))
        assertEquals("\${applicationId}.helper", provider.attr("authorities"))
    }

    @Test
    fun `the one boot receiver is the helper's, declared disabled and unexported`() {
        val boot = elements.filter { it.tagName == "action" && it.attr("name").endsWith("BOOT_COMPLETED") }
            .map { it.parentNode.parentNode as Element }

        assertEquals(listOf(".helper.HelperBootReceiver"), boot.map { it.attr("name") })
        assertEquals("false", boot.single().attr("enabled"))
        assertEquals("false", boot.single().attr("exported"))
    }

    private companion object {

        const val ANDROID = "http://schemas.android.com/apk/res/android"

        const val TOOLS = "http://schemas.android.com/tools"

        const val WORK_MANAGER = "androidx.work.WorkManagerInitializer"

        const val OKHTTP = "okhttp3.internal.platform.PlatformInitializer"

        const val EMOJI = "androidx.emoji2.text.EmojiCompatInitializer"
    }
}
