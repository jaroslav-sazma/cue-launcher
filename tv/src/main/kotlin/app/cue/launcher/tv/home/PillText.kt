package app.cue.launcher.tv.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.tv.material3.Text
import app.cue.launcher.tv.TvTokens
import kotlin.math.roundToInt

// A single line in a fixed-height pill, or level with one. Trap: centring a Text centres its line
// box, which the theme's inherited line height makes taller than a small pill, and where the glyphs
// sit in it is up to the font's ascent and descent, so the caps came out off centre, by a different
// amount in every font. The text is placed by its baseline instead, reporting only its cap height,
// so whatever centres it centres the caps; the rest of the glyphs overhang that box.
@Composable
internal fun PillText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    overflow: TextOverflow = TextOverflow.Clip,
) {
    Text(
        text = text,
        modifier = modifier.capCentered(style.fontSize),
        style = style,
        maxLines = 1,
        softWrap = false,
        overflow = overflow,
    )
}

private fun Modifier.capCentered(fontSize: TextUnit): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    val baseline = placeable[FirstBaseline]
    if (baseline == AlignmentLine.Unspecified || !fontSize.isSp) {
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    } else {
        val cap = (fontSize.toPx() * TvTokens.Type.CAP_HEIGHT).roundToInt()
        layout(placeable.width, cap) { placeable.place(0, cap - baseline) }
    }
}
