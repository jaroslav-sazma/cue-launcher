package app.cue.launcher.feature.reader

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import app.cue.launcher.designsystem.CueTheme
import app.cue.launcher.designsystem.LocalCueColors
import app.cue.launcher.designsystem.Tokens

// The reader reads none of the launcher's settings, so it has the system's dynamic colours and no
// custom accent. It has no wallpaper either: its own opaque surface is the ground.
@Composable
internal fun ReaderTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val scheme = remember(context, dark) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    }
    CueTheme(
        wallpaperLuminance = scheme.surface.luminance().toDouble(),
        isDark = dark,
        seededScheme = scheme,
        content = content,
    )
}

// Trap: a list item's outer corners and its pressed and dragged shapes all read the theme's large
// shape, which stays 16 dp for the settings' rows and sheets. Only the article rows' shapes are made
// under the design's 24 dp, once for the whole list, and everything else keeps the theme: the card's
// menu among it, whose groups read the same shape, as a popup takes the theme it is composed in.
@Composable
internal fun WithSegmentShapes(content: @Composable (SegmentShapes) -> Unit) {
    val outer = MaterialTheme.shapes
    val cards = remember(outer) { outer.copy(large = RoundedCornerShape(Tokens.Reader.cardRadius)) }
    MaterialTheme(shapes = cards) {
        val single = ListItemDefaults.segmentedShapes(0, 1)
        val first = ListItemDefaults.segmentedShapes(0, 2)
        val middle = ListItemDefaults.segmentedShapes(1, SEGMENT_MIDDLE_COUNT)
        val last = ListItemDefaults.segmentedShapes(1, 2)
        val segments = remember(single, first, middle, last) { SegmentShapes(single, first, middle, last) }
        MaterialTheme(shapes = outer) { content(segments) }
    }
}

@Immutable
internal class SegmentShapes(
    val single: ListItemShapes,
    val first: ListItemShapes,
    val middle: ListItemShapes,
    val last: ListItemShapes,
) {
    fun of(segment: Segment): ListItemShapes = when {
        segment.count == 1 -> single
        segment.index == 0 -> first
        segment.index == segment.count - 1 -> last
        else -> middle
    }
}

private const val SEGMENT_MIDDLE_COUNT = 3

internal val readerScreen: Color
    @Composable @ReadOnlyComposable
    get() = Tokens.Reader.screen(MaterialTheme.colorScheme, LocalCueColors.current.isDark)

internal val readerCard: Color
    @Composable @ReadOnlyComposable
    get() = Tokens.Reader.card(MaterialTheme.colorScheme, LocalCueColors.current.isDark)
