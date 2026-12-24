package app.cue.launcher.feature.reader

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ScreenLifecycleTest {

    private val events = ArrayList<String>()

    private var built: ScreenWork? = null

    private val work = object : ScreenWork {
        override fun start(load: Boolean) {
            events.add("start load=$load")
        }

        override fun stop() {
            events.add("stop")
        }
    }

    private val screens = StartedScreens()

    // Each activity instance has its own, as ReaderActivity holds it; the work is one per process.
    private fun instance() = ScreenLifecycle(peek = { built }, build = { work.also { built = it } }, screens)

    @Test
    fun `of two instances started at once, the first one's stop leaves the work running for the other`() {
        val below = instance()
        below.started(load = true)
        below.attach()
        val above = instance()
        above.started(load = false)
        above.attach()

        below.stopped(changingConfigurations = false)
        assertEquals(listOf("start load=true", "start load=false"), events)

        above.stopped(changingConfigurations = false)
        assertEquals(listOf("start load=true", "start load=false", "stop"), events)

        below.started(load = false)
        below.attach()
        below.stopped(changingConfigurations = false)
        assertEquals(listOf("start load=true", "start load=false", "stop", "start load=false", "stop"), events)
    }

    @Test
    fun `after a rotation the new instance's stop ends the work the old one started`() {
        val first = instance()
        first.started(load = true)
        first.attach()
        assertFalse(first.stopped(changingConfigurations = true))

        val second = instance()
        second.started(load = false)
        second.attach()
        second.stopped(changingConfigurations = false)

        assertEquals(listOf("start load=true", "start load=false", "stop"), events)
    }

    @Test
    fun `a stop before the work is built wins, and its load is owed to the next start`() {
        val screen = instance()
        screen.started(load = true)

        assertTrue(screen.stopped(changingConfigurations = true))
        screen.attach()

        assertTrue(events.isEmpty())
    }

    @Test
    fun `a stop of a screen that never built the work builds none`() {
        val screen = instance()
        screen.started(load = false)

        screen.stopped(changingConfigurations = false)

        assertNull(built)
        assertNull(ReaderGraphs.peek())
    }
}
