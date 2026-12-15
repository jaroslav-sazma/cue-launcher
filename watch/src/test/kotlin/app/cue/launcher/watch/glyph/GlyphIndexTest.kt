package app.cue.launcher.watch.glyph

import app.cue.launcher.designsystem.glyph.MDI_INDEX_ASSET
import app.cue.launcher.designsystem.glyph.parseMdiGlyphs
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.io.File

class GlyphIndexTest {

    private val asset: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .map { File(it, "designsystem/src/main/assets/$MDI_INDEX_ASSET") }
        .first { it.isFile }

    @Test
    fun `every name of the bundled index is found as the parsed index has it`() {
        val parsed = asset.useLines { parseMdiGlyphs(it) }
        val index = GlyphIndex(asset.readBytes())

        val wrong = parsed.names.filter { index.glyphOf(it) != parsed.glyphOf(it) }

        assertEquals(emptyList<String>(), wrong)
        assertEquals(parsed.glyphOf("gate"), index.glyphOf("mdi:Gate"))
    }

    @Test
    fun `a name it does not hold, a prefix of one or a comment is not found`() {
        val index = GlyphIndex(asset.readBytes())

        listOf("no-such-glyph", "gat", "gatex", "#", "", "zzzz", "0").forEach { name ->
            assertNull(index.glyphOf(name)) { name }
        }
        assertNull(index.glyphOf(null))
        assertNull(GlyphIndex(ByteArray(0)).glyphOf("gate"))
    }

    @Test
    fun `the first and the last line are found, with or without a newline at the end`() {
        val lines = "# comment\nab-testing F01C9\nabacus F16E0\nzodiac-virgo F0A8C"

        listOf(lines, "$lines\n").forEach { text ->
            val index = GlyphIndex(text.encodeToByteArray())
            assertEquals(String(Character.toChars(0xF01C9)), index.glyphOf("ab-testing"))
            assertEquals(String(Character.toChars(0xF0A8C)), index.glyphOf("zodiac-virgo"))
            assertEquals(String(Character.toChars(0xF16E0)), index.glyphOf("abacus"))
        }
    }
}
