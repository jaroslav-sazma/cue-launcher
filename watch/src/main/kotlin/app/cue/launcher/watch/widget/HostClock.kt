package app.cue.launcher.watch.widget

import android.annotation.SuppressLint
import android.util.Log
import androidx.compose.remote.creation.compose.state.RemoteBoolean
import androidx.compose.remote.creation.compose.state.RemoteInt
import androidx.compose.remote.creation.compose.state.RemoteTimeVariables
import androidx.compose.remote.creation.compose.state.rb
import androidx.compose.remote.creation.compose.state.ri
import app.cue.launcher.watch.stack.DAY
import app.cue.launcher.watch.stack.HALF_DAY
import app.cue.launcher.watch.stack.HostBoundary
import app.cue.launcher.watch.stack.HostWindow
import java.lang.reflect.Method

// The host's epoch second, which lets the widget's document switch entries by time with the app
// asleep. Remote Compose keeps it internal (alpha25): the getter carries its module's mangled name,
// so it is reached by reflection, and HostClockTest fails the build the day it moves or goes. Its
// date fields are no substitute: this host leaves year and day at 0. Null when the getter is gone;
// the widget then shows what holds at the render and logs that it cannot switch.
internal object HostClock {

    const val GETTER = "getEpochSecond\$androidx_compose_remote_remote_creation_expression"

    private val getter: Method? by lazy {
        try {
            RemoteTimeVariables::class.java.getMethod(GETTER)
        } catch (failure: NoSuchMethodException) {
            Log.w(TAG, "No host clock, the widget shows what holds at each render", failure)
            null
        }
    }

    fun epochSecond(): RemoteInt? = getter?.invoke(RemoteTimeVariables) as? RemoteInt

    // The local time of day comes along: the epoch second alone is too coarse (HostBoundary).
    fun time(): HostTime? = epochSecond()?.let { epochSecond ->
        HostTime(epochSecond, RemoteTimeVariables.hourOfDay * SECONDS_PER_HOUR + RemoteTimeVariables.secondOfHour)
    }

    private const val TAG = "CueWidget"
    private const val SECONDS_PER_HOUR = 3_600
}

internal class HostTime(val epochSecond: RemoteInt, val secondOfDay: RemoteInt) {

    // The time of day is an expression: as a reference the document holds it once and the host
    // evaluates it once, however many boundaries read it. createReference is restricted to Remote
    // Compose's own group in this alpha.
    @SuppressLint("RestrictedApi")
    fun shared(): HostTime = HostTime(epochSecond, secondOfDay.createReference())
}

internal fun holds(window: HostWindow, time: HostTime?): RemoteBoolean {
    if (time == null || window.isOpen) return true.rb
    val from = window.from?.let { passed(it, time) }
    val until = window.until?.let { passed(it, time).not() }
    return when {
        from != null && until != null -> from and until
        else -> from ?: until ?: true.rb
    }
}

// HostBoundary.passedAt, written for the host.
private fun passed(boundary: HostBoundary, time: HostTime): RemoteBoolean {
    val shifted = (time.secondOfDay + (DAY + HALF_DAY - boundary.localSecondOfDay)) % DAY
    val late = time.epochSecond.isGreaterThanOrEqualTo(boundary.late.toInt().ri)
    val early = time.epochSecond.isGreaterThanOrEqualTo(boundary.early.toInt().ri)
    return late or (early and shifted.isGreaterThanOrEqualTo(HALF_DAY.ri))
}
