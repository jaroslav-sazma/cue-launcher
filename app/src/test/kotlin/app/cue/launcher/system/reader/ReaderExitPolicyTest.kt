package app.cue.launcher.system.reader

import app.cue.launcher.system.reader.ReaderExitPolicy.Fired
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class ReaderExitPolicyTest {

    private val policy = ReaderExitPolicy(DELAY, LATE)

    private val away = { false }

    @Test
    fun `the last screen's stop after a WebView ran schedules the exit, which then ends the process`() {
        policy.started()

        assertTrue(policy.stopped(changingConfigurations = false, loaded = true, now = 0))
        assertEquals(Fired.EXIT, policy.fired(loaded = true, now = DELAY, inSight = away))
    }

    @Test
    fun `nothing is scheduled without a WebView, for a rotation, or while another screen is shown`() {
        policy.started()
        assertFalse(policy.stopped(changingConfigurations = false, loaded = false, now = 0))

        policy.started()
        assertFalse(policy.stopped(changingConfigurations = true, loaded = true, now = 0))

        policy.started()
        policy.started()
        assertFalse(policy.stopped(changingConfigurations = false, loaded = true, now = 0))
        assertEquals(Fired.NOTHING, policy.fired(loaded = true, now = DELAY, inSight = away))
    }

    @Test
    fun `a timer that ran late was frozen, and only waits again`() {
        policy.started()
        policy.stopped(changingConfigurations = false, loaded = true, now = 0)

        assertEquals(Fired.AGAIN, policy.fired(loaded = true, now = DELAY + LATE + 1, inSight = away))
        assertEquals(Fired.EXIT, policy.fired(loaded = true, now = 2 * DELAY + LATE + 1, inSight = away))
    }

    @Test
    fun `nothing ends while the reader is in sight, under a Custom Tab or a picker`() {
        policy.started()
        policy.stopped(changingConfigurations = false, loaded = true, now = 0)

        assertEquals(Fired.AGAIN, policy.fired(loaded = true, now = DELAY) { true })
    }

    @Test
    fun `a screen that started again keeps the process`() {
        policy.started()
        policy.stopped(changingConfigurations = false, loaded = true, now = 0)
        policy.started()

        assertEquals(Fired.NOTHING, policy.fired(loaded = true, now = DELAY, inSight = away))
    }

    @Test
    fun `a bridge call holds the exit off, and the last one to end schedules it`() {
        policy.callStarted()
        policy.callStarted()
        assertEquals(Fired.NOTHING, policy.fired(loaded = true, now = DELAY, inSight = away))

        assertFalse(policy.callEnded(loaded = true, now = 0))
        assertTrue(policy.callEnded(loaded = true, now = 0))
        assertEquals(Fired.EXIT, policy.fired(loaded = true, now = DELAY, inSight = away))
    }

    @Test
    fun `a call in a process that never ran a WebView schedules nothing`() {
        policy.callStarted()

        assertFalse(policy.callEnded(loaded = false, now = 0))
        assertEquals(Fired.NOTHING, policy.fired(loaded = false, now = DELAY, inSight = away))
    }

    @Test
    fun `a hold counts as a call until its first release, a second release counts nothing`() {
        val release = policy.hold()
        policy.callStarted()

        assertFalse(release(true, 0))
        assertFalse(release(true, 0))
        assertEquals(Fired.NOTHING, policy.fired(loaded = true, now = DELAY, inSight = away))
        assertTrue(policy.callEnded(loaded = true, now = 0))
    }

    @Test
    fun `calls on many binder threads at once leave the count exact, and only the last end schedules`() {
        val scheduled = AtomicInteger()
        policy.callStarted()
        (1..THREADS).map {
            thread {
                repeat(CALLS) {
                    policy.callStarted()
                    if (policy.callEnded(loaded = true, now = 0)) scheduled.incrementAndGet()
                }
            }
        }.forEach(Thread::join)

        assertEquals(0, scheduled.get())
        assertEquals(Fired.NOTHING, policy.fired(loaded = true, now = DELAY, inSight = away))
        assertTrue(policy.callEnded(loaded = true, now = 0))
        assertEquals(Fired.EXIT, policy.fired(loaded = true, now = DELAY, inSight = away))
    }

    private companion object {
        const val THREADS = 8
        const val CALLS = 2_000
        const val DELAY = 8_000L
        const val LATE = 2_000L
    }
}
