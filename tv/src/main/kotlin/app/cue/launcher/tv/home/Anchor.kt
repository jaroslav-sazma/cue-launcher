package app.cue.launcher.tv.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.currentReducedMotion
import app.cue.launcher.tv.spec

enum class AnchorArea { Continue, Dock, News, Inputs, Grid, Discover }

data class Anchor(val area: AnchorArea, val key: String)

const val DISCOVER_KEY_ENTRY = "discover-key"

// A Home row's filter card among the row's keys; no Watch Next key or show id has this form. It is
// never the anchor: the card hides while the header holds the screen.
const val FILTER_KEY = "filter"

@Composable
internal fun rememberGhostAlpha(ghost: Boolean): State<Float> = animateFloatAsState(
    targetValue = if (ghost) 1f else 0f,
    animationSpec = TvTokens.Motion.focusScale.spring.spec(currentReducedMotion),
    label = "ghost",
)

// Held while the page is not the active one: a page crossfading out would read the anchor of the page
// coming in and dim, or light, all its rows for its last frames.
@Composable
internal fun rememberRowAlpha(dimmed: Boolean): State<Float> {
    val target = if (dimmed) TvTokens.Focus.DIMMED_ROW_OPACITY else 1f
    val alpha = remember { Animatable(target) }
    val spec = TvTokens.Motion.focusScale.spring.spec<Float>(currentReducedMotion)
    val active = LocalPageActive.current()
    LaunchedEffect(target, active) {
        if (active) alpha.animateTo(target, spec)
    }
    return alpha.asState()
}

// The anchor's dashed outline, set off the item so it reads on any artwork; drawn outside the item
// and unclipped, so it goes before any clip.
internal fun Modifier.anchorGhost(alpha: State<Float>, shape: Shape): Modifier = drawWithCache {
    val outset = TvTokens.Ghost.outset.toPx()
    val outline = shape.createOutline(Size(size.width + 2 * outset, size.height + 2 * outset), layoutDirection, this)
    val dashes = floatArrayOf(TvTokens.Ghost.dashOn.toPx(), TvTokens.Ghost.dashOff.toPx())
    val stroke = Stroke(width = TvTokens.Focus.AnchorGhost.dash.toPx(), pathEffect = PathEffect.dashPathEffect(dashes))
    onDrawBehind {
        val shown = alpha.value
        if (shown > 0f) {
            translate(-outset, -outset) {
                drawOutline(outline, TvTokens.Focus.AnchorGhost.color, alpha = shown, style = stroke)
            }
        }
    }
}

// Modulated rather than layered, so a dimmed row's shadows and scaled items are not cut at its bounds.
internal fun Modifier.rowAlpha(alpha: State<Float>): Modifier = graphicsLayer {
    this.alpha = alpha.value
    compositingStrategy = CompositingStrategy.ModulateAlpha
}
