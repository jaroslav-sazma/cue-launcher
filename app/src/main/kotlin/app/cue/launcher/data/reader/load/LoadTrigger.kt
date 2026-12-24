package app.cue.launcher.data.reader.load

// How the reader's screen last stopped, kept in the activity's saved state so it outlives the
// process. The time is elapsedRealtime, which a change of the wall clock does not move.
data class ScreenStop(
    val stoppedAt: Long,
    // The reader was left for something it opened over itself: an article's Custom Tab, a file picker.
    val ownActivity: Boolean,
    val changingConfiguration: Boolean,
)

fun interface NetworkCheck {
    fun online(): Boolean
}

// A start of the screen loads, but not after a rebuild for a configuration change, not
// after less than a minute away, so switching the display off and on does not sweep the greyed
// articles away under the user's hands, and not on the return from something the reader opened itself
// within half an hour. With nothing saved it loads, and so it does when the elapsed time ran backwards,
// which only a restart of the phone does.
object LoadTrigger {

    const val AWAY_MILLIS = 60L * 1000

    const val OWN_ACTIVITY_MILLIS = 30L * 60 * 1000

    fun loadsOnStart(stop: ScreenStop?, now: Long): Boolean {
        val away = stop?.let { now - it.stoppedAt }
        return when {
            stop == null || away == null || away < 0 -> true
            stop.changingConfiguration -> false
            stop.ownActivity -> away >= OWN_ACTIVITY_MILLIS
            else -> away >= AWAY_MILLIS
        }
    }
}
