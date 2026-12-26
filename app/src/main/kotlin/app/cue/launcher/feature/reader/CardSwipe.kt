package app.cue.launcher.feature.reader

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.Tokens
import kotlinx.coroutines.CoroutineScope
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

@Stable
internal class CardSwipe {
    var offset by mutableFloatStateOf(0f)
        private set
    var width by mutableIntStateOf(0)
        private set
    private var dragging by mutableStateOf(false)

    // Taken when a drag starts, so the glyph under the card does not turn as the release toggles it.
    var glyphRead by mutableStateOf(false)
        private set
    private var hapticArmed = false
    private var read = false
    private var onToggle: () -> Unit = {}
    private var flingVelocity = 0f
    private var springSpec: AnimationSpec<Float> = spring()

    val draggable = DraggableState { offset += it }
    val armed by derivedStateOf { width > 0 && abs(offset) >= width * Tokens.Reader.SWIPE_THRESHOLD }
    // The spring overshoots its rest; the other side stays covered then.
    private var releasedSide by mutableFloatStateOf(0f)
    val side by derivedStateOf { sign(offset).takeIf { dragging || it == releasedSide } ?: 0f }
    val dragged by derivedStateOf { dragging || offset != 0f }

    fun update(read: Boolean, onToggle: () -> Unit, flingVelocity: Float, springSpec: AnimationSpec<Float>) {
        this.read = read
        this.onToggle = onToggle
        this.flingVelocity = flingVelocity
        this.springSpec = springSpec
    }

    fun resize(width: Int) {
        this.width = width
    }

    // True once as the card crosses into the armed range.
    fun crossed(armed: Boolean): Boolean = (armed && !hapticArmed).also { hapticArmed = armed }

    val onDragStarted: suspend CoroutineScope.(Offset) -> Unit = {
        dragging = true
        glyphRead = read
    }

    val onDragStopped: suspend CoroutineScope.(Float) -> Unit = { velocity ->
        dragging = false
        releasedSide = sign(offset)
        if (swipeToggles(offset, velocity, width * Tokens.Reader.SWIPE_THRESHOLD, flingVelocity)) onToggle()
        springBack(velocity)
    }

    // Through the drag's own mutex, so a new drag stops the spring where it is. Trap: the spring's steps
    // sum to a rounding residue, not to 0, which would keep the card out of its group, so it ends at 0.
    private suspend fun springBack(velocity: Float) = draggable.drag {
        val towardRest = velocity.takeIf { sign(it) != sign(offset) } ?: 0f
        animate(offset, 0f, initialVelocity = towardRest, animationSpec = springSpec) { value, _ ->
            dragBy(value - offset)
        }
        dragBy(-offset)
    }
}

@Composable
internal fun rememberCardSwipe(read: Boolean, onToggle: () -> Unit): CardSwipe {
    val swipe = remember { CardSwipe() }
    val flingVelocity = with(LocalDensity.current) { Tokens.Reader.swipeFlingVelocity.toPx() }
    val springBack = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    SideEffect { swipe.update(read, onToggle, flingVelocity, springBack) }
    return swipe
}

internal fun Modifier.cardSwipe(swipe: CardSwipe): Modifier = onSizeChanged { swipe.resize(it.width) }.draggable(
    state = swipe.draggable,
    orientation = Orientation.Horizontal,
    onDragStarted = swipe.onDragStarted,
    onDragStopped = swipe.onDragStopped,
)

// Absolute: the drag's deltas are physical, and the plain offset mirrors itself in RTL.
internal fun Modifier.swipeOffset(swipe: CardSwipe): Modifier =
    absoluteOffset { IntOffset(swipe.offset.roundToInt(), 0) }

// A release toggles the card past the threshold, or flung fast away from its rest; a fling back
// toward the rest keeps it even past the threshold, as Material's swipe-to-dismiss decided.
internal fun swipeToggles(offset: Float, velocity: Float, threshold: Float, flingVelocity: Float): Boolean = when {
    threshold <= 0f || offset == 0f -> false
    abs(velocity) >= flingVelocity -> sign(velocity) == sign(offset)
    else -> abs(offset) >= threshold
}

@Composable
internal fun BoxScope.SwipeBackground(swipe: CardSwipe, shape: Shape) {
    val haptics = LocalHapticFeedback.current
    // Read in composition rather than followed by a coroutine per card: it changes only at the threshold.
    val armed = swipe.armed
    SideEffect {
        if (swipe.crossed(armed)) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
    }
    val side = swipe.side
    if (side == 0f) return
    val scheme = MaterialTheme.colorScheme
    val scale by animateFloatAsState(
        targetValue = if (armed) Tokens.Reader.SWIPE_ARMED_SCALE else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "swipe-glyph",
    )
    Box(
        modifier = Modifier
            .matchParentSize()
            .clip(shape)
            .background(scheme.primaryContainer)
            .padding(horizontal = Tokens.Reader.swipePadding),
        // The side the card uncovers, by the physical direction it moved.
        contentAlignment = if (side > 0f) AbsoluteAlignment.CenterLeft else AbsoluteAlignment.CenterRight,
    ) {
        GlyphIcon(
            name = if (swipe.glyphRead) GLYPH_MARK_UNREAD else GLYPH_MARK_READ,
            modifier = Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
            size = Tokens.Reader.glyph,
            tint = scheme.onPrimaryContainer,
        )
    }
}
