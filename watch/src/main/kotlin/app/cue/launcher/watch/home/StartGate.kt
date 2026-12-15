package app.cue.launcher.watch.home

import app.cue.launcher.watch.datalayer.PhoneState
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

// What the app's screen stands on after a start: nothing yet (the skeleton), the stored stack marked
// as last known while the phone keeps quiet, or the phone's answer.
sealed interface StartView {
    data object Waiting : StartView

    data object LastKnown : StartView

    data class Answered(val state: PhoneState) : StartView
}

// Trap: the system's launch animation from the widget runs while the app starts, drawn by the system
// UI on a watch's few cores; whatever the app does meanwhile — storing, parsing, composing a list
// anew — takes its frames, and a swap of what the window shows mid-way makes it stutter. So the
// phone is asked at once, the round trip overlapping the animation, but its answer is applied only
// once the animation is over (entered), and the screen changes once: to the answer, or, when the
// phone has not answered within lateAfter of the start, to the stored stack marked as last known
// and later to the answer.
internal class StartGate(private val entered: StateFlow<Boolean>, private val lateAfter: Long = LATE_AFTER_MILLIS) {

    suspend fun <T : Any> run(
        fetch: suspend () -> T,
        apply: suspend (T) -> PhoneState,
        publish: (StartView) -> Unit,
    ) = coroutineScope {
        val answer = async { fetch() }
        val early = async { withTimeoutOrNull(lateAfter) { answer.await() } }
        entered.first { it }
        val answered = early.await() ?: run {
            publish(StartView.LastKnown)
            answer.await()
        }
        publish(StartView.Answered(apply(answered)))
    }
}

const val LATE_AFTER_MILLIS = 2_000L
