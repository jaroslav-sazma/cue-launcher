package app.cue.launcher.watch.glyph

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class TracedGlyphTest {

    private fun vector(name: String) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).build()

    // The trace that traced hands in is the switch to the tracing thread, so a lookup that never
    // calls it never leaves the caller's thread.
    @Test
    fun `a glyph traced before returns the same vector without going to the tracing thread`() = runBlocking {
        val open = vector("gate-open")

        assertSame(open, GlyphVectors.answeredOr(GlyphVectors.Glyph.Ready(open)) { error("dispatched to trace") })
    }

    @Test
    fun `a glyph the font was found to lack is not looked for again`() = runBlocking {
        assertNull(GlyphVectors.answeredOr(GlyphVectors.Glyph.Ready(null)) { error("dispatched to trace") })
    }

    @Test
    fun `a glyph not answered yet is traced`() = runBlocking {
        val open = vector("gate-open")
        var traced = 0

        assertSame(open, GlyphVectors.answeredOr(GlyphVectors.Glyph.Pending) { open.also { traced++ } })
        assertEquals(1, traced)
        assertNull(GlyphVectors.answeredOr(GlyphVectors.Glyph.Pending) { null }) {
            "a name the font lacks draws nothing rather than wait"
        }
    }
}
