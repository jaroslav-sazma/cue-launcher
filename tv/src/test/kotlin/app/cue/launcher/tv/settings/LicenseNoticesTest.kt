package app.cue.launcher.tv.settings

import app.cue.launcher.tv.continuewatching.XmlText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class LicenseNoticesTest {

    @Test
    fun `every notice the TV lists is a file the build packages`() {
        LicenseNotice.entries.forEach { notice ->
            assertTrue(sourceOf(notice.asset).isFile) { "${notice.asset} is neither in the root nor in LICENSES/" }
        }
    }

    @Test
    fun `every license text in LICENSES is listed on the TV`() {
        val listed = LicenseNotice.entries.map { it.asset }.toSet()
        val packaged = File(REPO_ROOT, "LICENSES").listFiles().orEmpty()
            .map { it.name }
            .filterNot { it.startsWith(".") }
            .toSet()

        assertEquals(emptySet<String>(), packaged - listed) { "license texts the TV does not offer" }
    }

    @Test
    fun `the GPL and the notice are listed too`() {
        val listed = LicenseNotice.entries.map { it.asset }

        assertTrue("LICENSE" in listed && "NOTICE" in listed)
        assertEquals(listed.size, listed.toSet().size) { "a text listed twice" }
    }

    @Test
    fun `every title and covers line is in both languages`() {
        LicenseNotice.entries.forEach { notice ->
            listOf(XmlText.english, XmlText.czech).forEach { text ->
                assertTrue(text.string(notice.title).isNotBlank()) { "${notice.name} title in ${text.locale}" }
                assertTrue(text.string(notice.covers).isNotBlank()) { "${notice.name} covers in ${text.locale}" }
            }
        }
    }

    private fun sourceOf(asset: String): File =
        File(REPO_ROOT, asset).takeIf(File::isFile) ?: File(REPO_ROOT, "LICENSES/$asset")

    private companion object {

        val REPO_ROOT: File = generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "LICENSES").isDirectory && File(it, "NOTICE").isFile }
    }
}
