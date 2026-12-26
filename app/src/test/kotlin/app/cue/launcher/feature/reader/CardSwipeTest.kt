package app.cue.launcher.feature.reader

import androidx.compose.animation.core.spring
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CardSwipeTest {

    @Test
    fun `a slow release toggles past the threshold either way and not under it`() {
        assertTrue(released(offset = THRESHOLD, velocity = 0f))
        assertTrue(released(offset = -THRESHOLD - 1, velocity = SLOW))
        assertFalse(released(offset = THRESHOLD - 1, velocity = 0f))
        assertFalse(released(offset = -THRESHOLD + 1, velocity = -SLOW))
    }

    @Test
    fun `a fling away from the rest toggles under the threshold`() {
        assertTrue(released(offset = SHORT, velocity = FLING))
        assertTrue(released(offset = -SHORT, velocity = -FLING))
    }

    @Test
    fun `a fling back toward the rest keeps the card past the threshold`() {
        assertFalse(released(offset = FAR, velocity = -FLING))
        assertFalse(released(offset = -FAR, velocity = FLING))
    }

    @Test
    fun `a card at rest or not measured yet never toggles`() {
        assertFalse(released(offset = 0f, velocity = FLING))
        assertFalse(swipeToggles(offset = FAR, velocity = 0f, threshold = 0f, flingVelocity = FLING))
    }

    @Test
    fun `the spring back ends exactly at rest, so the card goes back into its group`() {
        val spec = spring<Float>(dampingRatio = DAMPING, stiffness = STIFFNESS)
        for (steps in 1..DRAG_STEPS) {
            for (velocity in listOf(0f, -FLING * 3)) {
                val swipe = CardSwipe()
                swipe.resize(WIDTH)
                swipe.update(read = false, onToggle = {}, flingVelocity = FLING, springSpec = spec)
                runBlocking(Frames()) {
                    swipe.onDragStarted(this, Offset.Zero)
                    repeat(steps) { swipe.draggable.dispatchRawDelta(DRAG_STEP) }
                    swipe.onDragStopped(this, velocity)
                }
                assertEquals(0f, swipe.offset, "$steps steps at $velocity")
                assertFalse(swipe.dragged)
                assertEquals(0f, swipe.side)
            }
        }
    }

    @Test
    fun `a release toggles the card once, a fling back toward the rest not at all`() {
        for (velocity in listOf(0f, FLING * 3, -FLING * 3)) {
            val swipe = CardSwipe()
            var toggled = 0
            swipe.resize(WIDTH)
            swipe.update(read = false, onToggle = { toggled++ }, flingVelocity = FLING, springSpec = spring())
            runBlocking(Frames()) {
                swipe.onDragStarted(this, Offset.Zero)
                repeat(DRAG_STEPS) { swipe.draggable.dispatchRawDelta(DRAG_STEP) }
                assertTrue(swipe.armed)
                swipe.onDragStopped(this, velocity)
            }
            assertEquals(if (velocity < 0f) 0 else 1, toggled)
        }
    }

    private fun released(offset: Float, velocity: Float) =
        swipeToggles(offset = offset, velocity = velocity, threshold = THRESHOLD, flingVelocity = FLING)

    private class Frames : MonotonicFrameClock {
        private var now = 0L

        override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
            now += FRAME_NANOS
            return onFrame(now)
        }
    }

    private companion object {
        const val THRESHOLD = 300f
        const val FLING = 350f
        const val SLOW = 100f
        const val SHORT = 40f
        const val FAR = 500f
        const val WIDTH = 1080
        const val DRAG_STEPS = 37
        const val DRAG_STEP = 13.37f
        const val DAMPING = 0.6f
        const val STIFFNESS = 800f
        const val FRAME_NANOS = 16_666_667L
    }
}
