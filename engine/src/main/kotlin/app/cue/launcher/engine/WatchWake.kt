package app.cue.launcher.engine

import app.cue.launcher.data.scenario.Condition
import app.cue.launcher.data.scenario.RingerModeState
import app.cue.launcher.data.scenario.Scenario
import app.cue.launcher.data.scenario.TileContent
import java.util.Locale

// What the phone arms for the watch alone (see WatchSignal); the Mac's states come with the bridge's
// own window.
enum class WatchWake { BLUETOOTH, DO_NOT_DISTURB, CALENDAR }

fun watchWakes(scenarios: List<Scenario>): Set<WatchWake> =
    watchScenarios(scenarios).flatMap(Scenario::stateConditions).mapNotNullTo(mutableSetOf(), ::watchWakeOf)

// Exhaustive, so a new state is decided here as well: a SIGNALLED one needs a wake, or the bridge's
// window (WatchSupportTest holds the two together).
fun watchWakeOf(condition: Condition.StateCondition): WatchWake? = when (condition) {
    is Condition.BtConnected -> WatchWake.BLUETOOTH
    is Condition.RingerMode -> WatchWake.DO_NOT_DISTURB.takeIf { condition.mode == RingerModeState.DND }
    is Condition.CalendarEvent -> WatchWake.CALENDAR
    is Condition.MacNearby, is Condition.MacLocked -> null
    is Condition.TimeWindow,
    is Condition.Wifi,
    is Condition.Charging,
    is Condition.AudioOutput,
    is Condition.MediaPlaying,
    is Condition.HaState,
    is Condition.VaultUnlocked,
    -> null
}

// The devices the watch's Bluetooth wake listens for, upper-case; null when a bt_connected condition
// names none, as then any device may change what the watch shows.
fun watchBluetoothDevices(scenarios: List<Scenario>): Set<String>? {
    val conditions = watchScenarios(scenarios).flatMap(Scenario::stateConditions)
        .filterIsInstance<Condition.BtConnected>()
    val named = conditions.mapNotNull { it.mac?.takeIf(String::isNotBlank)?.uppercase(Locale.ROOT) }
    return named.toSet().takeIf { named.size == conditions.size }
}

// What a projection measures:the signalled states its scenarios read, and the Mac when one of their
// buttons shows its lock. The calendar is read on its own, over watchCalendarRange.
fun watchStateNeeds(scenarios: List<Scenario>): StateNeeds {
    val shown = watchScenarios(scenarios)
    val signalled = shown.flatMap(Scenario::stateConditions)
        .filter { watchSignal(it) == WatchSignal.SIGNALLED }
        .mapTo(mutableSetOf()) { it.aspect() }
    val locksMac = shown.any { scenario ->
        (scenario.content as? TileContent.Template)?.items?.any(::onlyLocksMac) == true
    }
    return StateNeeds(if (locksMac) signalled + StateAspect.MAC else signalled)
}
