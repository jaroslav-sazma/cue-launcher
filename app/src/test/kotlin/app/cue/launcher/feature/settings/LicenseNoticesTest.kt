package app.cue.launcher.feature.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class LicenseNoticesTest {

    @Test
    fun `every notice the app lists is a file the build packages`() {
        LicenseNotice.entries.forEach { notice ->
            assertTrue(sourceOf(notice.asset).isFile) { "${notice.asset} is neither in the root nor in LICENSES/" }
        }
    }

    @Test
    fun `every license text in LICENSES is listed in the app`() {
        val listed = LicenseNotice.entries.map { it.asset }.toSet()
        val packaged = File(REPO_ROOT, "LICENSES").listFiles().orEmpty()
            .map { it.name }
            .filterNot { it.startsWith(".") }
            .toSet()

        assertEquals(emptySet<String>(), packaged - listed) { "license texts the app does not offer" }
    }

    @Test
    fun `the notice declares the license as GPL-3 or later with the section 7 terms`() {
        val notice = File(REPO_ROOT, "NOTICE").readText().replace(Regex("\\s+"), " ")

        assertTrue(notice.contains("SPDX-License-Identifier: GPL-3.0-or-later"))
        assertTrue(notice.contains("either version 3 of the License, or (at your option) any later version"))
        assertTrue(notice.contains("section 7(c)") && notice.contains("section 7(e)"))
    }

    private fun sourceOf(asset: String): File =
        File(REPO_ROOT, asset).takeIf(File::isFile) ?: File(REPO_ROOT, "LICENSES/$asset")

    private companion object {

        val REPO_ROOT: File = generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "LICENSES").isDirectory && File(it, "NOTICE").isFile }
    }
}
