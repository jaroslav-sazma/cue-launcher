package app.cue.launcher.watch.widget

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import app.cue.launcher.watch.datalayer.redrawWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// Trap: a redraw asked for while the system's launch animation runs from the widget into the app
// cancels the animation's scale where it stands, and the app's window stays shrunk until it closes
// (Wear OS 7.1, the system UI's OriginRemoteTransition: CompScaleSpringAnimator canceled). The app's
// own start asks for one — the phone's fresh content, a stale render — and the phone's content may
// come meanwhile, so from the app's start a redraw waits for the animation's end
// (onEnterAnimationComplete), at most HOLD_MAX_MILLIS, or for the stop if that comes first. A redraw
// put off is also written down, so one a process took with it when it died goes at the next start.
object WidgetRedraws {

    // Past the animation's longest measured end after a cold start, should the system never call
    // onEnterAnimationComplete.
    const val HOLD_MAX_MILLIS = 1_500L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var hold: RedrawHold? = null

    private fun holdOf(context: Context): RedrawHold =
        hold ?: synchronized(this) {
            hold ?: RedrawHold(StoredPending(context.applicationContext)).also { hold = it }
        }

    fun hold(context: Context) = holdOf(context).hold()

    fun release(context: Context, reason: String) {
        val due = holdOf(context).release()
        Log.d(TAG, "Redraws released at the $reason${if (due) ", one due" else ""}")
        if (!due) return
        val app = context.applicationContext
        scope.launch { withTimeoutOrNull(RELEASE_BUDGET_MS) { redrawWidget(app) } }
    }

    internal fun admit(context: Context): Boolean = holdOf(context).admit()

    private const val RELEASE_BUDGET_MS = 8_000L
    private const val TAG = "CueWidget"
}

internal interface PendingRedraw {
    var pending: Boolean
}

private class StoredPending(private val context: Context) : PendingRedraw {

    override var pending: Boolean
        get() = widgetPreferences(context).getBoolean(REDRAW_PENDING, false)
        set(value) = widgetPreferences(context).edit { putBoolean(REDRAW_PENDING, value) }
}

internal class RedrawHold(private val store: PendingRedraw) {

    private var holders = 0
    private var pending: Boolean? = null

    @Synchronized
    fun hold() {
        holders++
    }

    // True when a redraw was put off, by this process or by one that died before it went, and is due.
    @Synchronized
    fun release(): Boolean {
        holders = (holders - 1).coerceAtLeast(0)
        return holders == 0 && pendingNow()
    }

    // False when the redraw has to wait for the release.
    @Synchronized
    fun admit(): Boolean {
        val admitted = holders == 0
        if (pendingNow() != !admitted) {
            pending = !admitted
            store.pending = !admitted
        }
        return admitted
    }

    private fun pendingNow(): Boolean = pending ?: store.pending.also { pending = it }
}

private const val REDRAW_PENDING = "redraw_pending"
