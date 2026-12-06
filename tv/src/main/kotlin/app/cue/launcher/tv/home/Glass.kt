package app.cue.launcher.tv.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import app.cue.launcher.tv.GlassTones
import app.cue.launcher.tv.TvTokens
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeSourceSelection
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource

// Live blur only on the static surfaces (02-DESIGN-TOKENY.md §3, 03-IMPLEMENTACE.md §8). Two layers
// feed it: the backdrop, and everything scrolling above it. The header and the dock's tray see only
// the backdrop, so a row scrolling never asks them to blur again; a side panel sees both, since it
// stands over the cards, and nothing scrolls while it is open.
internal enum class GlassLayer(val z: Float) { Backdrop(0f), Content(1f) }

internal enum class GlassReach { Backdrop, Everything }

// Null while the glass is opaque (TvAppearance): no source records and no effect runs.
internal val LocalGlassState = staticCompositionLocalOf<HazeState?> { null }

// Whether a title's backdrop stands behind the screen: a panel over the flat ground needs the denser
// tone, since there is nothing for the blur to show.
internal val LocalOverBackdrop = compositionLocalOf { false }

internal fun Modifier.glassSource(state: HazeState?, layer: GlassLayer): Modifier =
    if (state == null) this else hazeSource(state, zIndex = layer.z)

// What a pane of glass is made of: its blur under its tone and edge.
internal data class GlassLook(val shape: Shape, val blur: Dp, val tone: Color, val edge: Color, val edgeWidth: Dp)

// The glass itself: blur, then its tone and edge on top. Without a state it is the tone alone, which
// the caller has already made opaque.
internal fun Modifier.glassFill(state: HazeState?, look: GlassLook, reach: GlassReach): Modifier = clip(look.shape)
    .then(if (state == null) Modifier else Modifier.hazeBlur(input(state, reach), styleFor(look.blur)))
    .background(look.tone)
    .border(look.edgeWidth, look.edge, look.shape)

// Glass behind content that may scale past it, as a focused item in the header does: the pane
// clips, the content does not.
@Composable
internal fun GlassBox(
    look: GlassLook,
    reach: GlassReach,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier) {
        Box(Modifier.matchParentSize().glassFill(LocalGlassState.current, look, reach))
        content()
    }
}

internal fun GlassTones.thinLook(shape: Shape) = with(TvTokens.Material.Thin) {
    GlassLook(shape, blur, thin, thinEdge, edgeWidth)
}

internal fun GlassTones.regularLook(shape: Shape, tone: Color) = with(TvTokens.Material.Regular) {
    GlassLook(shape, blur, tone, regularEdge, edgeWidth)
}

internal fun GlassTones.thickLook(shape: Shape) = with(TvTokens.Material.Thick) {
    GlassLook(shape, blur, thick, thickEdge, edgeWidth)
}

private fun input(state: HazeState, reach: GlassReach): HazeInput = when (reach) {
    GlassReach.Backdrop -> HazeInput.Sources(state, selection = backdropOnly)
    GlassReach.Everything -> HazeInput.Sources(state, selection = HazeSourceSelection.All)
}

// Hoisted: a refined selection and a style block both compare by identity, and a new one per
// composition would rebuild the effect on every frame.
private val backdropOnly = HazeSourceSelection.All.where { it.zIndex < GlassLayer.Content.z }

// Src, not the default SrcOver: the saturated blur replaces the plain one rather than stacking on it.
private val saturate = HazeColorEffect.colorFilter(
    ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(TvTokens.Material.SATURATE) }),
    BlendMode.Src,
)

// The ground under the blur: left transparent, a pane over the flat ground shows the content under it
// sharp beside its blurred copy, through as much of the tone as is not opaque.
private val styles = listOf(TvTokens.Material.Thin.blur, TvTokens.Material.Regular.blur, TvTokens.Material.Thick.blur)
    .associateWith { radius ->
        HazeBlurStyle {
            blurRadius(radius)
            backgroundColor(TvTokens.Colors.bg)
            noiseFactor(TvTokens.Material.NOISE)
            colorEffects(listOf(saturate))
        }
    }

private fun styleFor(blur: Dp): HazeBlurStyle = styles.getValue(blur)
