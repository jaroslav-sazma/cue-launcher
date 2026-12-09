package app.cue.launcher.tv.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.currentReducedMotion
import app.cue.launcher.tv.spec

internal const val EXPANDED = 0f
internal const val COLLAPSED = 1f
private const val HERO_FADE_SPAN = 0.3f

internal val noLift: () -> Float = { EXPANDED }

// How far Home's rows rise when the hero is empty; the collapse's progress scales it.
internal val homeRowsLift = TvTokens.Layout.rowsTopCompact - TvTokens.Layout.rowsTopCollapsed

@Stable
internal class HeroCollapse {
    val progress = Animatable(EXPANDED)
    val lift: () -> Float = { progress.value }

    private val covered by derivedStateOf { progress.value >= COLLAPSED }
    private var last: HeroContent? = null
    private var settledOnHome = false
    private var settledReturns = 0

    // Collapsing, Home's hero keeps what it said until the rising rows have covered it, rather than
    // blanking at once and leaving the hole to close afterwards. It takes the collapse as asked, not
    // the animation's target, which the effect sets a frame later.
    fun heroOf(content: HeroContent?, onHome: Boolean, collapsing: Boolean): HeroContent? = when {
        !onHome -> content
        content != null -> content.also { last = it }
        collapsing && !covered -> last
        else -> null
    }

    // Only a change on the Home page in view moves; Home switching in, its first known state, or a
    // return from another app with Home (TvHomeState.returns) shows up already settled. A null
    // target (still loading) keeps the layout where it is.
    suspend fun settle(collapsed: Boolean?, onHome: Boolean, spec: AnimationSpec<Float>?, returns: Int) {
        if (collapsed == null) return
        val target = if (collapsed) COLLAPSED else EXPANDED
        val move = settledOnHome && onHome && spec != null && returns == settledReturns
        settledOnHome = onHome
        settledReturns = returns
        if (move) progress.animateTo(target, spec) else progress.snapTo(target)
    }
}

// Reduced motion shows the final state without the slide. The News detail's rise is the same motion
// the other way round (02-DESIGN-TOKENY.md §8): its progress is how far the rows have risen for it.
@Composable
internal fun rememberHeroCollapse(
    collapsed: Boolean?,
    onHome: Boolean,
    returns: Int,
    transition: TvTokens.Transition = TvTokens.Motion.heroCollapse,
): HeroCollapse {
    val collapse = remember { HeroCollapse() }
    val reduced = currentReducedMotion
    val spec = transition.spring.spec<Float>(reduced).takeUnless { reduced }
    LaunchedEffect(collapse, collapsed, onHome, returns) { collapse.settle(collapsed, onHome, spec, returns) }
    return collapse
}

// The hero is drawn only above the rows' top edge, so the two never overlap mid-motion, and it is
// gone within the first part of the lift: the edge reaches the hint line almost at once, the title
// only halfway, and text sliced by the edge must not be seen at full strength. Coordinates are the
// screen's: the modifier goes before the hero's top padding.
internal fun Modifier.heroReveal(lift: () -> Float): Modifier = this
    .graphicsLayer { alpha = (COLLAPSED - lift() / HERO_FADE_SPAN).coerceIn(0f, 1f) }
    .drawWithContent {
        val edge = (TvTokens.Layout.rowsTopCompact - homeRowsLift * lift()).toPx()
        clipRect(bottom = edge) { this@drawWithContent.drawContent() }
    }

// A row a rise passes over is gone within the first part of it, as the hero is.
internal fun fadeOver(lift: Float): Float = (1f - lift / TvTokens.NewsDetail.FADE_SPAN).coerceIn(0f, 1f)
