package app.cue.launcher.watch.stack

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.wear.compose.material3.PlaceholderDefaults
import androidx.wear.compose.material3.placeholder
import androidx.wear.compose.material3.placeholderShimmer
import androidx.wear.compose.material3.rememberPlaceholderState
import app.cue.launcher.watch.glyph.GlyphVectors

// Whether the launch animation is over, so a placeholder may shimmer.
val LocalShimmer = compositionLocalOf { false }

// Wear's placeholder over whatever is not known yet, its content hidden. Trap: while any placeholder
// is in the composition, AppScaffold's animation loop asks for a frame every vsync, whether anything
// shimmers or not, so during the launch animation, which needs every frame the system UI can draw,
// the same shape is painted plain, and a placeholder leaves the composition as soon as what it
// stood for is known.
@Composable
fun Modifier.loading(shape: Shape = PlaceholderDefaults.shape): Modifier {
    if (!LocalShimmer.current) {
        val color = PlaceholderDefaults.color
        return drawWithContent { drawOutline(shape.createOutline(size, layoutDirection, this), color) }
    }
    val state = rememberPlaceholderState(isVisible = true)
    return placeholderShimmer(state, shape).placeholder(state, shape)
}

// A glyph traced off the main thread; Pending until then, which the cell draws as a placeholder of
// the glyph's own size. Trap: produceState keeps its value when its keys change, so a glyph that a
// Home Assistant answer or a new content changes is always taken anew (nextGlyph), and until it is
// traced the cell keeps the one it showed rather than blink.
@Composable
fun rememberGlyph(names: List<String>, size: Dp): State<GlyphVectors.Glyph> {
    val context = LocalContext.current
    return produceState(GlyphVectors.cachedOf(names, size), names, size) {
        value = nextGlyph(GlyphVectors.cachedOf(names, size)) { GlyphVectors.traced(context, names, size) }
    }
}

internal suspend fun nextGlyph(cached: GlyphVectors.Glyph, trace: suspend () -> ImageVector?): GlyphVectors.Glyph =
    cached as? GlyphVectors.Glyph.Ready ?: GlyphVectors.Glyph.Ready(trace())

@Composable
fun GlyphPlaceholder(size: Dp, contentDescription: String? = null) {
    val described = contentDescription?.let { Modifier.semantics { this.contentDescription = it } } ?: Modifier
    Box(Modifier.size(size).then(described).loading())
}
