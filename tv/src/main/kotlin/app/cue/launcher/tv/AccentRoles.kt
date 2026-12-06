package app.cue.launcher.tv

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import app.cue.launcher.designsystem.ContrastEngine

@Immutable
data class AccentRoles(
    val accent: Color,
    val onAccent: Color,
    val eyebrow: Color,
    val container: Color,
    val containerOutline: Color,
    val onContainer: Color,
) {
    // 02-DESIGN-TOKENY.md §9: the TV has no wallpaper, so the accent seeds the Material scheme. It is one
    // hue on the flat ground rather than a tonal palette, which is all a Material surface here shows.
    fun colorScheme(): ColorScheme {
        val containerTone = container.compositeOver(TvTokens.Colors.bg)
        val raised = TvTokens.Material.ReducedTransparency.regular
        val highest = TvTokens.Material.ReducedTransparency.thick
        return darkColorScheme(
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = containerTone,
            onPrimaryContainer = onContainer,
            inversePrimary = accent,
            secondary = accent,
            onSecondary = onAccent,
            secondaryContainer = containerTone,
            onSecondaryContainer = onContainer,
            tertiary = accent,
            onTertiary = onAccent,
            tertiaryContainer = containerTone,
            onTertiaryContainer = onContainer,
            background = TvTokens.Colors.bg,
            onBackground = TvTokens.Colors.textPrimary,
            surface = TvTokens.Colors.bg,
            onSurface = TvTokens.Colors.textPrimary,
            surfaceVariant = raised,
            onSurfaceVariant = TvTokens.Colors.textSecondary,
            surfaceTint = accent,
            outline = TvTokens.Colors.textTertiary,
            outlineVariant = highest,
            inverseSurface = TvTokens.Colors.textPrimary,
            inverseOnSurface = TvTokens.Colors.bg,
            surfaceBright = highest,
            surfaceDim = TvTokens.Colors.bg,
            surfaceContainerLowest = TvTokens.Colors.bg,
            surfaceContainerLow = TvTokens.Colors.bg,
            surfaceContainer = raised,
            surfaceContainerHigh = raised,
            surfaceContainerHighest = highest,
            scrim = TvTokens.Colors.scrimPanel.copy(alpha = 1f),
        )
    }

    companion object {

        fun derive(accentRgb: Int): AccentRoles {
            val accent = opaqueRgb(accentRgb)
            val container = accent.copy(alpha = TvTokens.Accent.CONTAINER_ALPHA)
            val rgb = accent.toRgb()
            return AccentRoles(
                accent = accent,
                onAccent = opaqueRgb(ContrastEngine.glyphInkOn(rgb)),
                eyebrow = opaqueRgb(ContrastEngine.fitOn(rgb, accentTextGround.toRgb())),
                container = container,
                containerOutline = accent.copy(alpha = TvTokens.Accent.CONTAINER_OUTLINE_ALPHA),
                onContainer = opaqueRgb(
                    ContrastEngine.fitOn(rgb, container.compositeOver(accentTextGround).toRgb()),
                ),
            )
        }
    }
}

val LocalAccentRoles = staticCompositionLocalOf { AccentRoles.derive(TvTokens.Accent.DEFAULT) }

// Accent text sits on the flat ground or on a surface laid over it — the header's groups, the side
// panels — and is fitted against the brightest of them, so it holds wherever it appears.
internal val accentTextGround: Color = listOf(
    TvTokens.Colors.bg,
    TvTokens.Material.Thick.tone.compositeOver(TvTokens.Colors.bg),
    TvTokens.Material.Regular.toneOnFlatBg.compositeOver(TvTokens.Colors.bg),
).maxBy { it.luminance() }

private const val RGB_MASK = 0xFFFFFF

private fun opaqueRgb(rgb: Int): Color = Color(rgb and RGB_MASK).copy(alpha = 1f)

private fun Color.toRgb(): Int = toArgb() and RGB_MASK
