package app.cue.launcher.system.watch

import android.content.Intent
import app.cue.launcher.wearcontract.WatchOpenLink
import app.cue.launcher.wearcontract.WearCapabilities
import app.cue.launcher.wearcontract.WearPaths
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class WatchLinkManifestTest {

    private val document by lazy {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "app/src/main/AndroidManifest.xml").isFile }
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        factory.newDocumentBuilder().parse(File(root, "app/src/main/AndroidManifest.xml"))
    }

    private fun component(tag: String, simpleName: String): Element {
        val nodes = document.getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
            .single { it.android("name") == ".system.watch.$simpleName" }
    }

    private val service: Element by lazy { component("service", WatchLinkService::class.java.simpleName) }

    private fun Element.android(name: String): String = getAttributeNS(ANDROID, name)

    private fun Element.children(tag: String): List<Element> {
        val nodes = getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    @Test
    fun `Play services wakes the phone only for a watch's requests and its app's capability, never for data`() {
        assertEquals(
            setOf(REQUEST_RECEIVED, CAPABILITY_CHANGED),
            service.children("action").map { it.android("name") }.toSet(),
        )
    }

    @Test
    fun `each path is listed exactly, and every one of them is the protocol's`() {
        val filters = service.children("intent-filter").groupBy { it.children("action").single().android("name") }
        val requests = filters.getValue(REQUEST_RECEIVED).flatMap { it.children("data") }
        val capability = filters.getValue(CAPABILITY_CHANGED).flatMap { it.children("data") }

        (requests + capability).forEach { entry ->
            assertEquals("wear", entry.android("scheme"))
            assertEquals("", entry.android("pathPrefix")) { "a prefix would wake the phone for paths it ignores" }
        }
        assertEquals(
            setOf(
                WearPaths.HELLO,
                WearPaths.CONTENT_REQUEST,
                WearPaths.TAP,
                WearPaths.OPEN_TOKEN,
                WearPaths.PLACE,
                WearPaths.HA_STATES,
            ),
            requests.map { it.android("path") }.toSet(),
        )
        assertEquals(listOf("/${WearCapabilities.WATCH}"), capability.map { it.android("path") })
    }

    @Test
    fun `the link the watch opens reaches the trampoline alone, and only in exactly its form`() {
        val activity = component("activity", WatchOpenActivity::class.java.simpleName)
        val filter = activity.children("intent-filter").single()
        val data = filter.children("data").single()

        assertEquals("true", activity.android("exported")) { "the phone's Wear OS app starts it as a link" }
        assertEquals("true", activity.android("noHistory"))
        assertEquals("true", activity.android("excludeFromRecents"))
        assertTrue(activity.hasAttributeNS(ANDROID, "taskAffinity"))
        assertEquals("", activity.android("taskAffinity")) { "it must not join the home screen's task" }
        assertEquals(listOf(Intent.ACTION_VIEW), filter.children("action").map { it.android("name") })
        assertEquals(
            setOf(Intent.CATEGORY_DEFAULT, Intent.CATEGORY_BROWSABLE),
            filter.children("category").map { it.android("name") }.toSet(),
        )
        assertEquals(WatchOpenLink.SCHEME, data.android("scheme"))
        assertEquals("\${applicationId}", data.android("host")) { "a debug build's link must not open the release" }
        assertEquals(WatchOpenLink.PATH, data.android("path"))
        listOf("pathPrefix", "pathPattern", "pathAdvancedPattern", "mimeType").forEach { attribute ->
            assertEquals("", data.android(attribute)) { "$attribute would widen the filter" }
        }
        val elsewhere = document.getElementsByTagName("data").let { nodes ->
            (0 until nodes.length).map { nodes.item(it) as Element }
        }.filter { it.android("scheme") == WatchOpenLink.SCHEME }
        assertEquals(listOf(data), elsewhere) { "no other component may take the watch's links" }
    }

    @Test
    fun `the watch's wakes are declared off, so a phone without a watch never runs them`() {
        val receiver = component("receiver", WatchBluetoothReceiver::class.java.simpleName)
        val job = component("service", WatchCalendarJob::class.java.simpleName)

        assertEquals("false", receiver.android("enabled"))
        assertEquals(
            listOf(
                "android.bluetooth.device.action.ACL_CONNECTED",
                "android.bluetooth.device.action.ACL_DISCONNECTED",
                "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED",
                "android.bluetooth.headset.profile.action.CONNECTION_STATE_CHANGED",
            ),
            receiver.children("action").map { it.android("name") },
        )
        assertEquals("", receiver.android("permission")) { "the Bluetooth module may not hold one asked of it" }
        assertEquals("false", job.android("exported"))
        assertEquals("android.permission.BIND_JOB_SERVICE", job.android("permission"))
        assertTrue(job.children("intent-filter").isEmpty())
    }

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
        const val REQUEST_RECEIVED = "com.google.android.gms.wearable.REQUEST_RECEIVED"
        const val CAPABILITY_CHANGED = "com.google.android.gms.wearable.CAPABILITY_CHANGED"
    }
}
