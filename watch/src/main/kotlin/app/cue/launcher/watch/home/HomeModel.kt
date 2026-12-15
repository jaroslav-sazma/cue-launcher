package app.cue.launcher.watch.home

import androidx.lifecycle.ViewModel
import app.cue.launcher.watch.datalayer.PhoneState
import app.cue.launcher.watch.stack.LiveStates
import app.cue.launcher.watch.stack.StackCard
import app.cue.launcher.wearcontract.WatchLayout
import kotlinx.coroutines.flow.MutableStateFlow

// What the app's screen stands on, kept with the activity's ViewModel so that a recreation — a font
// size or a language changed — shows it as it was and, while a connected phone's answer is recent,
// asks the phone nothing anew (startPlanOf): what the start applied (view), the cards read once it
// was (released), the skeleton's templates, the remembered places shown with no phone in range, the
// cards on screen and the phone's Home Assistant answer.
// Nothing here follows the system; whatever fills it lives behind the screen's start (WatchHome).
class HomeModel : ViewModel() {
    val view = MutableStateFlow<StartView>(StartView.Waiting)
    val released = MutableStateFlow(false)
    val skeleton = MutableStateFlow<List<WatchLayout>?>(null)
    val cards = MutableStateFlow<List<StackCard>?>(null)
    val offline = MutableStateFlow<List<StackCard>?>(null)
    val visible = MutableStateFlow<Set<String>>(emptySet())
    val live = MutableStateFlow<LiveStates?>(null)

    // Set by the activity a recreation makes, and taken by its first start.
    private var restored = false

    private var created = false

    // True for a model the activity had before it was recreated.
    fun attach(): Boolean = created.also {
        restored = it
        created = true
    }

    fun takeRestored(): Boolean = restored.also { restored = false }

    // The skeleton's templates for the first frame, read once.
    fun prepare(skeleton: () -> List<WatchLayout>) {
        if (this.skeleton.value == null) this.skeleton.value = skeleton()
    }

    // A start that asks the phone anew shows nothing of what the screen showed before: the skeleton
    // of the stack stored now until the phone answers, never the old cards unmarked as if current. A
    // screen that shows the skeleton already keeps it.
    fun restart(skeleton: () -> List<WatchLayout>) {
        if (view.value == StartView.Waiting && cards.value == null) return
        view.value = StartView.Waiting
        cards.value = null
        offline.value = null
        live.value = null
        this.skeleton.value = skeleton()
    }
}

enum class StartPlan {
    // A recreation that had a connected phone's answer less than a minute old: as it was.
    KEEP,

    // A connected phone answered less than a minute ago: taken as current, nothing asked.
    REUSE,

    // Any other recreation — while the phone was being asked, or long after its answer: asked again,
    // what shows stays until the answer, marked as last known when it is late.
    RESUME,

    // Asked anew, from the skeleton.
    RESTART,
}

fun startPlanOf(view: StartView, restored: Boolean, recent: PhoneState.Connected?): StartPlan = when {
    restored && recent != null && view is StartView.Answered -> StartPlan.KEEP
    recent != null -> StartPlan.REUSE
    restored -> StartPlan.RESUME
    else -> StartPlan.RESTART
}
