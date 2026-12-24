package app.cue.launcher.system.reader

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

// ReaderProcessExit's decisions, without its handler and its kill. A true answer, or AGAIN, means the
// exit is to be scheduled delayMillis after now; loaded is whether a WebView has run in the process.
class ReaderExitPolicy(private val delayMillis: Long, private val lateMillis: Long) {

    enum class Fired { NOTHING, AGAIN, EXIT }

    private val shown = AtomicInteger()

    private val calls = AtomicInteger()

    @Volatile
    private var dueAt = 0L

    fun started() {
        shown.incrementAndGet()
    }

    fun stopped(changingConfigurations: Boolean, loaded: Boolean, now: Long): Boolean {
        shown.updateAndGet { (it - 1).coerceAtLeast(0) }
        return !changingConfigurations && schedules(loaded, now)
    }

    fun callStarted() {
        calls.incrementAndGet()
    }

    fun callEnded(loaded: Boolean, now: Long): Boolean = calls.decrementAndGet() == 0 && schedules(loaded, now)

    // Holds the exit off like a call, until the returned release runs, once or more.
    fun hold(): (loaded: Boolean, now: Long) -> Boolean {
        callStarted()
        val released = AtomicBoolean()
        return { loaded, now -> released.compareAndSet(false, true) && callEnded(loaded, now) }
    }

    // A timer that ran late was frozen with the process, and the thaw may be the reader coming back.
    fun fired(loaded: Boolean, now: Long, inSight: () -> Boolean): Fired = when {
        shown.get() != 0 || calls.get() != 0 || !loaded -> Fired.NOTHING
        now - dueAt > lateMillis || inSight() -> if (schedules(loaded, now)) Fired.AGAIN else Fired.NOTHING
        else -> Fired.EXIT
    }

    private fun schedules(loaded: Boolean, now: Long): Boolean {
        if (shown.get() != 0 || !loaded) return false
        dueAt = now + delayMillis
        return true
    }
}
