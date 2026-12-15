package app.cue.launcher.feature.home

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.designsystem.rememberReducedMotion
import kotlinx.coroutines.delay

// Static at first, so a read that lands at once reads as nothing more than the glyph appearing; the
// breath starts only once the wait shows, and never under reduced motion. The opacity is read while
// drawing, so the breath redraws the block without recomposing the chip.
@Composable
internal fun GlyphPlaceholder(
    size: Dp,
    ink: Color,
    modifier: Modifier = Modifier,

    // The glyph's own, so an icon-only chip keeps its name while it waits.
    contentDescription: String? = null,
) {
    val reducedMotion = rememberReducedMotion()
    var breathing by remember { mutableStateOf(false) }
    LaunchedEffect(reducedMotion) {
        if (reducedMotion) return@LaunchedEffect
        delay(Tokens.GlyphPlaceholder.BREATH_DELAY_MS)
        breathing = true
    }
    val opacity = if (breathing) breathOpacity() else remember { mutableStateOf(Tokens.GlyphPlaceholder.OPACITY) }
    val described = contentDescription?.let { Modifier.semantics { this.contentDescription = it } } ?: Modifier
    Box(modifier = modifier.size(size).then(described), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(size * Tokens.GlyphPlaceholder.SIZE_FRACTION)
                .drawBehind {
                    val corner = this.size.minDimension * Tokens.GlyphPlaceholder.CORNER_FRACTION
                    drawRoundRect(
                        color = ink.copy(alpha = ink.alpha * opacity.value),
                        cornerRadius = CornerRadius(corner, corner),
                    )
                },
        )
    }
}

@Composable
private fun breathOpacity(): State<Float> = rememberInfiniteTransition(label = "glyph placeholder").animateFloat(
    initialValue = Tokens.GlyphPlaceholder.OPACITY,
    targetValue = Tokens.GlyphPlaceholder.BREATH_OPACITY,
    animationSpec = infiniteRepeatable(
        animation = tween(Tokens.GlyphPlaceholder.BREATH_HALF_PERIOD_MS),
        repeatMode = RepeatMode.Reverse,
    ),
    label = "glyph placeholder opacity",
)
