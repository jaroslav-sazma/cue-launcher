package app.cue.launcher.tv.home

import app.cue.launcher.tv.TvTokens
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StepPaceTest {

    @Test
    fun `a single press glides`() {
        val pace = StepPace()

        pace.onStep(atMillis = 1_000, repeat = false)

        assertFalse(pace.rapid)
    }

    @Test
    fun `presses slower than 8 Hz glide`() {
        val pace = StepPace()

        pace.onStep(atMillis = 1_000, repeat = false)
        pace.onStep(atMillis = 1_000 + TvTokens.Behavior.RAPID_STEP_MS, repeat = false)

        assertFalse(pace.rapid)
    }

    @Test
    fun `presses faster than 8 Hz jump`() {
        val pace = StepPace()

        pace.onStep(atMillis = 1_000, repeat = false)
        pace.onStep(atMillis = 1_000 + TvTokens.Behavior.RAPID_STEP_MS - 1, repeat = false)

        assertTrue(pace.rapid)
    }

    @Test
    fun `a held key jumps from its first repeat until it is released`() {
        val pace = StepPace()

        pace.onStep(atMillis = 1_000, repeat = false)
        pace.onStep(atMillis = 1_400, repeat = true)
        assertTrue(pace.rapid)

        pace.onRelease()
        assertFalse(pace.rapid)
    }
}
