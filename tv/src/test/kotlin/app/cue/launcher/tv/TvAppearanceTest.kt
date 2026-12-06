package app.cue.launcher.tv

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TvAppearanceTest {

    @Test
    fun `animations on keep motion and live glass`() {
        val appearance = TvAppearance.of(animatorDurationScale = 1f)

        assertFalse(appearance.reducedMotion)
        assertFalse(appearance.reducedTransparency)
        assertEquals(GlassTones.Live, appearance.glass)
    }

    @Test
    fun `removed animations reduce motion and make the glass opaque`() {
        val appearance = TvAppearance.of(animatorDurationScale = 0f)

        assertTrue(appearance.reducedMotion)
        assertTrue(appearance.reducedTransparency)
        assertEquals(GlassTones.Opaque, appearance.glass)
    }

    @Test
    fun `the opaque glass is fully opaque and never blurs`() {
        with(GlassTones.Opaque) {
            listOf(thin, regular, regularOnFlatBg, thick).forEach { assertEquals(1f, it.alpha) }
            assertFalse(blurs)
            assertEquals(TvTokens.Material.ReducedTransparency.thick, thick)
            assertEquals(TvTokens.Material.ReducedTransparency.regular, regular)
            assertEquals(TvTokens.Material.ReducedTransparency.edge, thickEdge)
        }
    }

    @Test
    fun `the live glass is the token tones`() {
        with(GlassTones.Live) {
            assertTrue(blurs)
            assertEquals(TvTokens.Material.Thin.tone, thin)
            assertEquals(TvTokens.Material.Regular.tone, regular)
            assertEquals(TvTokens.Material.Regular.toneOnFlatBg, regularOnFlatBg)
            assertEquals(TvTokens.Material.Thick.tone, thick)
        }
    }
}
