package app.cue.launcher.watch.widget

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RedrawHoldTest {

    private class Store(override var pending: Boolean = false) : PendingRedraw

    private class CountingStore(initial: Boolean = false) : PendingRedraw {
        var writes = 0
        private var value = initial

        override var pending: Boolean
            get() = value
            set(next) {
                writes++
                value = next
            }
    }

    @Test
    fun `with nothing holding a redraw goes at once and nothing waits`() {
        val store = Store()
        val hold = RedrawHold(store)
        assertTrue(hold.admit())
        hold.hold()
        assertFalse(hold.release())
        assertFalse(store.pending)
    }

    @Test
    fun `a redraw asked for during the hold waits for its release, once`() {
        val store = Store()
        val hold = RedrawHold(store)
        hold.hold()
        assertFalse(hold.admit())
        assertFalse(hold.admit())
        assertTrue(store.pending) { "written down, should the process die before the release" }
        assertTrue(hold.release())
        assertTrue(hold.admit())
        assertFalse(store.pending) { "cleared as the redraw goes" }
        hold.hold()
        assertFalse(hold.release())
    }

    @Test
    fun `the redraw waits for the last of two holds`() {
        val hold = RedrawHold(Store())
        hold.hold()
        hold.hold()
        assertFalse(hold.admit())
        assertFalse(hold.release())
        assertFalse(hold.admit())
        assertTrue(hold.release())
    }

    @Test
    fun `a release with no hold before it holds nothing back`() {
        val hold = RedrawHold(Store())
        assertFalse(hold.release())
        assertTrue(hold.admit())
    }

    @Test
    fun `a redraw a dead process put off goes at the next release`() {
        val hold = RedrawHold(Store(pending = true))
        hold.hold()
        assertTrue(hold.release())
    }

    @Test
    fun `the flag is written only when it changes`() {
        val store = CountingStore()
        val hold = RedrawHold(store)
        hold.admit()
        hold.admit()
        hold.hold()
        hold.admit()
        hold.admit()
        hold.release()
        hold.admit()
        assertEquals(2, store.writes)
    }
}
