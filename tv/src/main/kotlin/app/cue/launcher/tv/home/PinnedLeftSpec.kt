package app.cue.launcher.tv.home

import android.os.SystemClock
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationVector
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.VectorizedFiniteAnimationSpec
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import app.cue.launcher.tv.TvTokens

// Pinned-left (01-UX-CHOVANI.md §12, 03-IMPLEMENTACE.md §5): a card brought into view always lands
// with its start on the row's first content column, so the row slides under a still focus. The
// scrollable clamps at either end on its own, which keeps the last card from leaving the edge.
//
// Traps: the spec is asked again on every frame of the scroll and must converge to zero, so it returns
// the remaining distance rather than a fixed step. And the offset it gets follows a graphicsLayer
// scale between the scrollable and the focused node, which would pin the scaled edge instead; FocusTile
// therefore keeps its focus target outside the focus scale.
//
// lead is how far a row's filter card moves the column right at this frame (PinnedRow). Read live, it
// moves with the cards themselves, so a card brought into view while the row shifts lands on the
// column as the shift ends instead of chasing it.
internal class PinnedLeftSpec(
    private val leadingPx: Float,
    glide: FiniteAnimationSpec<Float>,
    private val steps: StepPace = StepPace(),
    private val lead: () -> Float = { 0f },
) : BringIntoViewSpec {

    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        offset - leadingPx - lead()

    // Deprecated in foundation 1.13 but still the spec the scrollable animates with, read once when an
    // animation starts; a key repeating faster than 02-DESIGN-TOKENY.md §8's 8 Hz must not glide, and
    // the running spring keeps being retargeted rather than restarted, so the jump is decided per frame.
    @Suppress("OVERRIDE_DEPRECATION")
    override val scrollAnimationSpec: AnimationSpec<Float> = GlideOrJump(glide) { steps.rapid }
}

// The pace of the arrow presses a row sees: rapid while they come faster than 8 Hz, or repeat.
internal class StepPace {
    var rapid: Boolean = false
        private set
    private var lastStepAt: Long? = null

    fun onStep(atMillis: Long, repeat: Boolean) {
        val last = lastStepAt
        rapid = repeat || last != null && atMillis - last < TvTokens.Behavior.RAPID_STEP_MS
        lastStepAt = atMillis
    }

    fun onRelease() {
        rapid = false
    }
}

internal fun Modifier.stepPace(pace: StepPace, vertical: Boolean = false): Modifier = onPreviewKeyEvent { event ->
    val step = if (vertical) {
        event.key == Key.DirectionUp || event.key == Key.DirectionDown
    } else {
        event.key == Key.DirectionLeft || event.key == Key.DirectionRight
    }
    if (!step) return@onPreviewKeyEvent false
    when (event.type) {
        KeyEventType.KeyDown -> {
            val repeat = event.nativeKeyEvent.repeatCount > 0
            pace.onStep(event.nativeKeyEvent.eventTime, repeat)
            // A repeat already stale when it reaches the row is consumed: on a TV whose step costs
            // more than the repeat interval the queue would only grow, and focus freezes, then leaps.
            repeat && SystemClock.uptimeMillis() - event.nativeKeyEvent.eventTime > TvTokens.Behavior.STALE_STEP_MS
        }
        KeyEventType.KeyUp -> {
            pace.onRelease()
            false
        }
        else -> false
    }
}

private class GlideOrJump(
    private val glide: FiniteAnimationSpec<Float>,
    private val jump: () -> Boolean,
) : FiniteAnimationSpec<Float> {
    override fun <V : AnimationVector> vectorize(
        converter: TwoWayConverter<Float, V>,
    ): VectorizedFiniteAnimationSpec<V> {
        val inner = glide.vectorize(converter)
        return object : VectorizedFiniteAnimationSpec<V> {
            override fun getValueFromNanos(
                playTimeNanos: Long,
                initialValue: V,
                targetValue: V,
                initialVelocity: V,
            ): V = when {
                jump() -> targetValue
                else -> inner.getValueFromNanos(playTimeNanos, initialValue, targetValue, initialVelocity)
            }

            override fun getVelocityFromNanos(
                playTimeNanos: Long,
                initialValue: V,
                targetValue: V,
                initialVelocity: V,
            ): V = inner.getVelocityFromNanos(playTimeNanos, initialValue, targetValue, initialVelocity)

            override fun getDurationNanos(initialValue: V, targetValue: V, initialVelocity: V): Long =
                inner.getDurationNanos(initialValue, targetValue, initialVelocity)
        }
    }
}
