package app.cue.launcher.watch.widget

import android.annotation.SuppressLint
import androidx.compose.remote.creation.compose.state.RemoteBoolean
import androidx.compose.remote.creation.compose.state.RemoteInt
import androidx.compose.remote.creation.compose.state.RemoteTimeVariables
import androidx.compose.remote.creation.compose.state.rb
import androidx.compose.remote.creation.compose.state.ri
import app.cue.launcher.watch.stack.HostWindow
import app.cue.launcher.watch.stack.MINUTES_PER_DAY

// hostElapsed, written for the host: the minutes since the render's minute, from the only part of
// the host's clock that costs no repaint every second (HostWindow). As a reference the document holds
// the expression once and the host evaluates it once, however many windows read it.
// createReference is restricted to Remote Compose's own group in this alpha.
@SuppressLint("RestrictedApi")
internal fun hostElapsed(renderMinute: Int): RemoteInt =
    ((RemoteTimeVariables.minuteOfDay + (MINUTES_PER_DAY - renderMinute)) % MINUTES_PER_DAY).createReference()

// HostWindow.holdsAt, written for the host; without the clock every window is open.
internal fun holds(window: HostWindow, elapsed: RemoteInt?): RemoteBoolean {
    if (elapsed == null || window.isOpen) return true.rb
    val from = window.from?.let { elapsed.isGreaterThanOrEqualTo(it.ri) }
    val until = window.until?.let { elapsed.isGreaterThanOrEqualTo(it.ri).not() }
    return when {
        from != null && until != null -> from and until
        else -> from ?: until ?: true.rb
    }
}
