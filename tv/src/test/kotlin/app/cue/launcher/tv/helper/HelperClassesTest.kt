package app.cue.launcher.tv.helper

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.util.jar.JarFile

class HelperClassesTest {

    // The helper runs in app_process with a 16 MB heap: what it loads stays the platform's and the
    // Kotlin standard library's, never the app's coroutines, DI or Compose.
    @Test
    fun `the classes the helper runs refer to no coroutines, DI or Compose`() {
        val classes = helperClasses()

        assertTrue("HelperMain" in classes) { "no helper classes in ${classes.keys}" }
        assertTrue(classes.keys.any { it.startsWith("Helper$") }) { "no helper classes in ${classes.keys}" }
        classes.forEach { (name, bytes) ->
            // The Compose compiler marks classes with an annotation the runtime never loads.
            val text = bytes.toString(Charsets.ISO_8859_1).replace(STABILITY_INFERRED, "")
            FORBIDDEN.forEach { assertFalse(it in text) { "$name refers to $it" } }
        }
    }

    // By simple name, from the directory or the jar the app's classes are on the test classpath in.
    private fun helperClasses(): Map<String, ByteArray> {
        val root = File(requireNotNull(HelperMain::class.java.protectionDomain).codeSource.location.toURI())
        fun wanted(path: String): String? = path.removePrefix(PACKAGE).takeIf { path.startsWith(PACKAGE) }
            ?.removeSuffix(".class")?.takeIf { name ->
                '/' !in name && HELPER.any { name == it || name.startsWith("$it$") }
            }
        if (root.isDirectory) {
            return File(root, PACKAGE).listFiles().orEmpty()
                .mapNotNull { file -> wanted(PACKAGE + file.name)?.let { it to file.readBytes() } }
                .toMap()
        }
        return JarFile(root).use { jar ->
            jar.entries().toList().mapNotNull { entry ->
                wanted(entry.name)?.let { it to jar.getInputStream(entry).use { input -> input.readBytes() } }
            }.toMap()
        }
    }

    private companion object {
        const val PACKAGE = "app/cue/launcher/tv/helper/"
        val HELPER = listOf(
            "HelperMain", "HelperMainKt", "Helper",
            "HelperRoster", "HelperRosterKt", "HelperExit", "HelperCall",
            "HelperProtocol", "HelperIdentity", "HelperFeatures",
            "HelperArgs", "HelperArgsKt", "HelperSystem", "HelperSystemKt",
            "HelperYoutube", "HelperMedia", "HelperTracker", "HelperTrackerKt", "HelperLog", "HelperLogKt",
            "CobaltNavigation", "MediaSessions",
        )
        val FORBIDDEN = listOf("kotlinx/coroutines", "androidx/compose", "dev/zacsweers/metro")
        const val STABILITY_INFERRED = "Landroidx/compose/runtime/internal/StabilityInferred;"
    }
}
