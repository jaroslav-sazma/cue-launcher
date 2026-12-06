package app.cue.launcher.tv.home

import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PinnedLeftSpecTest {

    private val spec = PinnedLeftSpec(leadingPx = 96f, glide = spring())

    @Test
    fun `a card further right scrolls the row until its start reaches the first column`() {
        assertEquals(448f, spec.calculateScrollDistance(offset = 544f, size = 416f, containerSize = 1920f))
    }

    @Test
    fun `a card to the left of the column scrolls the row back`() {
        assertEquals(-448f, spec.calculateScrollDistance(offset = -352f, size = 416f, containerSize = 1920f))
    }

    @Test
    fun `a card in the column needs no scroll, so the request ends`() {
        assertEquals(0f, spec.calculateScrollDistance(offset = 96f, size = 416f, containerSize = 1920f))
    }

    // With a filter card the cards are pinned in the column after it: 48 dp safe area, the card's
    // 60 dp and the row's 16 dp gap, 124 dp, at 2 px per dp.
    private val behindFilter = PinnedLeftSpec(leadingPx = 248f, glide = spring())

    @Test
    fun `behind a filter card the first card stays where it is`() {
        assertEquals(0f, behindFilter.calculateScrollDistance(offset = 248f, size = 416f, containerSize = 1920f))
    }

    @Test
    fun `behind a filter card the next card scrolls into the column after it`() {
        assertEquals(448f, behindFilter.calculateScrollDistance(offset = 696f, size = 416f, containerSize = 1920f))
    }

    @Test
    fun `the filter card itself asks to scroll back, which the row's start clamps`() {
        assertEquals(-152f, behindFilter.calculateScrollDistance(offset = 96f, size = 120f, containerSize = 1920f))
    }

    // The scrollable animates the remaining distance towards zero, frame by frame.
    @Test
    fun `an unhurried press glides, a rapid one lands at once`() {
        val pace = StepPace()
        @Suppress("DEPRECATION")
        val animation = PinnedLeftSpec(leadingPx = 96f, glide = spring(), steps = pace)
            .scrollAnimationSpec.vectorize(Float.VectorConverter)
        val zero = AnimationVector1D(0f)
        val frame = { animation.getValueFromNanos(FRAME_NANOS, AnimationVector1D(448f), zero, zero).value }

        pace.onStep(atMillis = 1_000, repeat = false)
        assertTrue(frame() > 0f)

        pace.onStep(atMillis = 1_050, repeat = false)
        assertEquals(0f, frame())
    }

    private companion object {
        const val FRAME_NANOS = 16_000_000L
    }
}
