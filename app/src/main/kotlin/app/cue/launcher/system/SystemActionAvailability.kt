package app.cue.launcher.system

import android.content.Context
import app.cue.launcher.data.scenario.SystemActionType
import app.cue.launcher.system.reader.ReaderLink

// Read anew at every call: Google TV can be installed, disabled or removed while the launcher runs,
// and the reader switched on or off. A given readerOn is the switch a restore will leave.
fun unavailableSystemActions(context: Context, readerOn: Boolean? = null): Set<SystemActionType> =
    unavailableSystemActions(
        tvRemoteResolves = tvRemoteResolves(context),
        readerOn = readerOn ?: ReaderLink.enabledIn(context),
    )

fun unavailableSystemActions(tvRemoteResolves: Boolean, readerOn: Boolean): Set<SystemActionType> = buildSet {
    if (!tvRemoteResolves) add(SystemActionType.TV_REMOTE)
    if (!readerOn) add(SystemActionType.OPEN_READER)
}
