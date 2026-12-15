package app.cue.launcher.watch.stack

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import app.cue.launcher.watch.glyph.GlyphVectors
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class NextGlyphTest {

    private fun vector(name: String) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).build()

    // A cell keeps its glyph state across the change of its names (produceState), so the next one is
    // never decided by what it showed: a ready glyph is no reason to keep it.
    @Test
    fun `a glyph traced before is taken at once, and one that is not is traced`() = runBlocking {
        val open = vector("gate-open")
        var traced = 0

        val cached = nextGlyph(GlyphVectors.Glyph.Ready(open)) { error("traced again") }
        val fresh = nextGlyph(GlyphVectors.Glyph.Pending) { open.also { traced++ } }

        assertSame(open, (cached as GlyphVectors.Glyph.Ready).vector)
        assertSame(open, (fresh as GlyphVectors.Glyph.Ready).vector)
        assertEquals(1, traced)
        assertEquals(GlyphVectors.Glyph.Ready(null), nextGlyph(GlyphVectors.Glyph.Pending) { null }) {
            "a name the font lacks draws nothing rather than wait"
        }
    }
}
