package app.cue.launcher.watch

import app.cue.launcher.designsystem.ContrastEngine
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File

// The face is drawn from watchface/design, not from code, so nothing ties its colours to the
// launchers' tokens but this test. It holds the colours the face shares with them; the accent
// palette beyond the default and the ambient greys are the face's own and stay in the design.
class WatchFaceTokensContractTest {

    @Test
    fun `the readouts take the launchers' inks`() {
        val active = section(design("layout_measured.json"), "\"active\"")

        assertEquals(hex(ContrastEngine.INK_PRIMARY_LIGHT), color(active, "text"))
        assertEquals(hex(ContrastEngine.INK_SECONDARY_LIGHT), color(active, "icon"))
    }

    @Test
    fun `the default accent is the launchers' dark accent`() {
        val accent = section(design("scene.json"), "\"accent\"")
        val default = Regex(""""default":\s*"(\w+)"""").find(accent)!!.groupValues[1]
        val colors = """"colors":\s*\[\s*"(#\w{6})",\s*"(#\w{6})""""
        val option = Regex("""\{\s*"id":\s*"$default",\s*"key":\s*"(\w+)",\s*$colors""").find(accent)!!.groupValues

        assertEquals("mint", option[1])
        assertEquals(hex(ContrastEngine.ACCENT_DARK), option[2].uppercase())
        assertEquals(hex(ContrastEngine.ACCENT_DARK), option[3].uppercase())
    }

    private fun design(name: String): String = File(REPO_ROOT, "watchface/design/$name").readText()

    private fun section(json: String, key: String): String = json.substring(json.indexOf(key))

    private fun color(section: String, key: String): String =
        Regex(""""$key":\s*"(#\w{6})"""").find(section)!!.groupValues[1].uppercase()

    private fun hex(rgb: Int) = "#%06X".format(rgb)

    private companion object {
        val REPO_ROOT: File = generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "watchface/design/scene.json").isFile }
    }
}
