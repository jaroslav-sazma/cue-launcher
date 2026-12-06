package app.cue.launcher.tv

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import app.cue.launcher.designsystem.ContrastEngine
import app.cue.launcher.designsystem.TARGET_RATIO
import app.cue.launcher.designsystem.contrastRatio
import app.cue.launcher.designsystem.relativeLuminance
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource

class AccentRolesTest {

    @Test
    fun `the default accent is the warm white`() {
        val roles = AccentRoles.derive(TvTokens.Accent.DEFAULT)

        assertEquals(TvTokens.Colors.textPrimary, roles.accent)
        assertEquals(roles.accent, roles.eyebrow)
        assertEquals(roles.accent, roles.onContainer)
    }

    @Test
    fun `a dark accent lifts its text`() {
        val roles = AccentRoles.derive(ContrastEngine.ACCENT_LIGHT)

        assertNotEquals(roles.accent, roles.eyebrow)
        assertNotEquals(roles.accent, roles.onContainer)
        assertTrue(roles.eyebrow.rgbLuminance() > roles.accent.rgbLuminance())
        assertTrue(roles.onContainer.rgbLuminance() > roles.accent.rgbLuminance())
    }

    @ParameterizedTest(name = "accent #{0}")
    @ValueSource(strings = ["F2EEE9", "FFFFFF", "8FD3C4", "2F6B60", "1B6EF3", "D93025", "777777", "000000"])
    fun `every accent role reads on what it sits on`(hex: String) {
        val roles = AccentRoles.derive(hex.toInt(HEX))

        assertReads(roles.eyebrow, accentTextGround, "eyebrow")
        assertReads(roles.onContainer, roles.container.compositeOver(accentTextGround), "onContainer")
    }

    @ParameterizedTest(name = "swatch #{0}")
    @MethodSource("palette")
    fun `every swatch of the picker reads on what it sits on`(hex: String) {
        val roles = AccentRoles.derive(hex.toInt(HEX))

        assertReads(roles.eyebrow, accentTextGround, "eyebrow")
        assertReads(roles.onContainer, roles.container.compositeOver(accentTextGround), "onContainer")
    }

    @Test
    fun `the container keeps the accent at the design's alphas`() {
        val roles = AccentRoles.derive(ContrastEngine.ACCENT_LIGHT)

        assertEquals(roles.accent.copy(alpha = TvTokens.Accent.CONTAINER_ALPHA), roles.container)
        assertEquals(roles.accent.copy(alpha = TvTokens.Accent.CONTAINER_OUTLINE_ALPHA), roles.containerOutline)
    }

    @Test
    fun `a stored alpha byte does not reach the roles`() {
        val withAlpha = 0x80000000.toInt() or ContrastEngine.ACCENT_LIGHT

        assertEquals(AccentRoles.derive(ContrastEngine.ACCENT_LIGHT), AccentRoles.derive(withAlpha))
    }

    @ParameterizedTest(name = "#{0} seeds the Material scheme")
    @MethodSource("palette")
    fun `the accent seeds the Material scheme on the flat ground`(hex: String) {
        val roles = AccentRoles.derive(hex.toInt(HEX))
        val scheme = roles.colorScheme()

        assertEquals(roles.accent, scheme.primary)
        assertEquals(roles.accent, scheme.secondary)
        assertEquals(roles.onContainer, scheme.onPrimaryContainer)
        assertEquals(1f, scheme.primaryContainer.alpha)
        assertEquals(TvTokens.Colors.bg, scheme.background)
        assertEquals(TvTokens.Colors.bg, scheme.surface)
        assertEquals(TvTokens.Colors.bg, scheme.surfaceDim)
        assertEquals(TvTokens.Material.ReducedTransparency.thick, scheme.surfaceBright)
        assertReads(scheme.inverseOnSurface, scheme.inverseSurface, "inverseOnSurface")
        assertReads(scheme.onPrimary, scheme.primary, "onPrimary")
        assertReads(scheme.onPrimaryContainer, scheme.primaryContainer, "onPrimaryContainer")
    }

    private fun assertReads(ink: Color, ground: Color, role: String) {
        val ratio = contrastRatio(ink.rgbLuminance(), ground.rgbLuminance())
        assertTrue(ratio >= TARGET_RATIO) { "$role reads only %.2f:1".format(ratio) }
    }

    private fun Color.rgbLuminance(): Double = relativeLuminance(toArgb() and RGB_MASK)

    private companion object {
        const val HEX = 16
        const val RGB_MASK = 0xFFFFFF

        @JvmStatic
        fun palette(): List<String> = TvTokens.Accent.PALETTE.map { "%06X".format(it and RGB_MASK) }
    }
}
