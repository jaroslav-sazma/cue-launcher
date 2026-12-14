package app.cue.launcher.watch.widget

import android.content.Context
import app.cue.launcher.watch.R
import app.cue.launcher.watch.datalayer.PeerStatus
import app.cue.launcher.watch.stack.WidgetPlan

internal sealed interface WidgetFace {

    val summary: String

    // No phone in range: nothing it sent is shown, since nothing it sent can be acted on — but for a
    // remembered place that Maps on the watch can walk to, which the stack face shows instead.
    data object Offline : WidgetFace {
        override val summary = "phone not in range"
    }

    data class Notice(val status: PeerStatus) : WidgetFace {
        override val summary get() = "notice $status"
    }

    data class Stack(val plan: WidgetPlan) : WidgetFace {
        override val summary get() =
            "${plan.shown.size} candidates, ${plan.counted.size} counted, host clock ${plan.timed}"
    }
}

// Out of range, what was last learnt of the phone's app may be old, and a remembered place that
// opens here needs nothing of it, so the place wins over a notice; in range the notice comes first.
internal fun faceOf(
    inRange: Boolean?,
    offlinePlace: Boolean,
    status: PeerStatus,
    stack: () -> WidgetFace.Stack,
): WidgetFace = when {
    inRange == false -> if (offlinePlace) stack() else WidgetFace.Offline
    status in NOTICES -> WidgetFace.Notice(status)
    else -> stack()
}

private val NOTICES = setOf(PeerStatus.APP_MISSING, PeerStatus.PHONE_OUTDATED, PeerStatus.WATCH_OUTDATED)

// The small container lays the card out in a row, every other one in a column.
internal enum class WidgetSize { COMPACT, LARGE }

// Resolved before the document is captured, in the locale of the render.
internal class WidgetTexts(context: Context) {
    val name: String = context.getString(R.string.main_title)
    val empty: String = context.getString(R.string.stack_empty)
    val phoneAway: String = context.getString(R.string.widget_phone_away)
    val appMissing: String = context.getString(R.string.phone_missing_title)
    val phoneOutdated: String = context.getString(R.string.phone_outdated_title)
    val watchOutdated: String = context.getString(R.string.watch_outdated_title)

    // The count is known only on the host, which joins it into the description there.
    private val more = context.getString(R.string.widget_more_description, PLACEHOLDER).split(PLACEHOLDER)
    val morePrefix: String = more.first()
    val moreSuffix: String = more.getOrElse(1) { "" }

    fun notice(status: PeerStatus): String = when (status) {
        PeerStatus.PHONE_OUTDATED -> phoneOutdated
        PeerStatus.WATCH_OUTDATED -> watchOutdated
        else -> appMissing
    }

    private companion object {
        const val PLACEHOLDER = "\u0000"
    }
}
