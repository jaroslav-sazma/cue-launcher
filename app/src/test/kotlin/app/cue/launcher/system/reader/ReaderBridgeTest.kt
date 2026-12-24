package app.cue.launcher.system.reader

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

// ReaderLink finds the provider by the authority it builds; one that drifted from the manifest's
// would leave every switching off without its bridge, and only a log line would say so.
class ReaderBridgeTest {

    @Test
    fun `the bridge's authority is the one the manifest gives the provider`() {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val document = factory.newDocumentBuilder().parse(File(REPO_ROOT, MANIFEST))
        val providers = document.getElementsByTagName("provider")
        val provider = (0 until providers.length)
            .map { providers.item(it) as Element }
            .single { it.getAttributeNS(ANDROID, "name") == PROVIDER }

        assertEquals(provider.getAttributeNS(ANDROID, "authorities"), ReaderBridge.authority(APPLICATION_ID))
    }

    private companion object {

        const val MANIFEST = "app/src/main/AndroidManifest.xml"

        const val ANDROID = "http://schemas.android.com/apk/res/android"

        const val PROVIDER = ".system.reader.ReaderConfigProvider"

        const val APPLICATION_ID = "\${applicationId}"

        val REPO_ROOT: File = generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "fixtures/scenarios").isDirectory }
    }
}
