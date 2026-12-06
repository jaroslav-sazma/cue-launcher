package app.cue.launcher.tv.home

import android.view.KeyEvent.ACTION_DOWN
import android.view.KeyEvent.ACTION_UP
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ConfirmKeyTest {

    @Test
    fun `a press that begins here arms the key and its release confirms`() {
        assertEquals(ConfirmStep(armed = true, completes = false), confirmStep(armed = false, ACTION_DOWN, 0))
        assertEquals(ConfirmStep(armed = false, completes = true), confirmStep(armed = true, ACTION_UP, 0))
    }

    @Test
    fun `a release whose press began elsewhere confirms nothing`() {
        assertEquals(ConfirmStep(armed = false, completes = false), confirmStep(armed = false, ACTION_UP, 0))
    }

    @Test
    fun `repeats of a press that began elsewhere never arm the key`() {
        assertEquals(ConfirmStep(armed = false, completes = false), confirmStep(armed = false, ACTION_DOWN, 1))
        assertEquals(ConfirmStep(armed = false, completes = false), confirmStep(armed = false, ACTION_DOWN, 7))
    }

    @Test
    fun `repeats of a press that began here keep it armed`() {
        assertEquals(ConfirmStep(armed = true, completes = false), confirmStep(armed = true, ACTION_DOWN, 3))
    }

    @Test
    fun `other actions change nothing`() {
        assertEquals(ConfirmStep(armed = true, completes = false), confirmStep(armed = true, OTHER_ACTION, 0))
    }

    @Test
    fun `a held press followed through the key keeps one confirm per release`() {
        val key = ConfirmKey()

        val steps = listOf(ACTION_DOWN to 0, ACTION_DOWN to 1, ACTION_DOWN to 2, ACTION_UP to 0, ACTION_UP to 0)
            .map { (action, repeat) -> key.completes(action, repeat) }

        assertEquals(listOf(false, false, false, true, false), steps)
    }

    @Test
    fun `a reset drops the press in progress`() {
        val key = ConfirmKey()
        key.completes(ACTION_DOWN, 0)

        key.reset()

        assertEquals(false, key.completes(ACTION_UP, 0))
    }

    @Test
    fun `the repeats and the release of a long press that opened the page are swallowed`() {
        val press = FreshPress()

        val steps = listOf(ACTION_DOWN to 1, ACTION_DOWN to 2, ACTION_UP to 0).map { (action, repeat) ->
            press.stale(action, repeat)
        }

        assertEquals(listOf(true, true, true), steps)
    }

    @Test
    fun `a press that begins on the page passes, held or not`() {
        val press = FreshPress()

        val steps = listOf(ACTION_DOWN to 0, ACTION_DOWN to 1, ACTION_UP to 0, ACTION_DOWN to 0, ACTION_UP to 0)
            .map { (action, repeat) -> press.stale(action, repeat) }

        assertEquals(listOf(false, false, false, false, false), steps)
    }

    private companion object {
        const val OTHER_ACTION = -1
    }
}
