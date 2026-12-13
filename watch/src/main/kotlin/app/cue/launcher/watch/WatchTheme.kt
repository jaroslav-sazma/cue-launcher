package app.cue.launcher.watch

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.LocalTimeSource
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.dynamicColorScheme
import app.cue.launcher.designsystem.ContrastEngine
import app.cue.launcher.designsystem.Tokens

// The watch's own palette when the system offers one; Wear's dynamicColorScheme is null unless the
// user has turned dynamic color on, and then the app falls back to the phone launcher's dark accent.
@Composable
fun WatchTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colorScheme = remember(context) { dynamicColorScheme(context) ?: CueColorScheme }
    MaterialTheme(colorScheme = colorScheme) {
        CompositionLocalProvider(LocalTimeSource provides StartedTimeSource, content = content)
    }
}

// The widget's fallback too: its host swaps in the system's colours whenever it has them.
internal val CueColorScheme = ColorScheme(
    primary = opaque(ContrastEngine.ACCENT_DARK),
    primaryDim = opaque(ContrastEngine.ACCENT_DARK),
    onPrimary = opaque(ContrastEngine.INK_PRIMARY_DARK),
    primaryContainer = opaque(ContrastEngine.ACCENT_LIGHT),
    onPrimaryContainer = opaque(ContrastEngine.INK_PRIMARY_LIGHT),
    secondary = opaque(ContrastEngine.ACCENT_DARK),
    secondaryDim = opaque(ContrastEngine.ACCENT_DARK),
    onSecondary = opaque(ContrastEngine.INK_PRIMARY_DARK),
    secondaryContainer = opaque(Tokens.Watch.Palette.SECONDARY_CONTAINER),
    onSecondaryContainer = opaque(ContrastEngine.INK_PRIMARY_LIGHT),
    surfaceContainerLow = opaque(Tokens.Watch.Palette.SURFACE_LOW),
    surfaceContainer = opaque(ContrastEngine.DARK_SURFACE_TONE),
    surfaceContainerHigh = opaque(Tokens.Watch.Palette.SURFACE_HIGH),
    onSurface = opaque(ContrastEngine.INK_PRIMARY_LIGHT),
    onSurfaceVariant = opaque(ContrastEngine.INK_SECONDARY_LIGHT),
    outline = opaque(Tokens.Watch.Palette.OUTLINE),
    outlineVariant = opaque(Tokens.Watch.Palette.OUTLINE_VARIANT),
    onBackground = opaque(ContrastEngine.INK_PRIMARY_LIGHT),
)

internal fun opaque(rgb: Int): Color = Color(OPAQUE or rgb.toLong())

private const val OPAQUE = 0xFF000000
