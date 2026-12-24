package app.cue.launcher.engine

import app.cue.launcher.data.scenario.Condition
import app.cue.launcher.data.scenario.ConditionMatch
import app.cue.launcher.data.scenario.ConditionType
import app.cue.launcher.data.scenario.RingerModeState
import app.cue.launcher.data.scenario.Scenario
import app.cue.launcher.data.scenario.SystemActionType
import app.cue.launcher.data.scenario.TapAction
import app.cue.launcher.data.scenario.TemplateItem
import app.cue.launcher.data.scenario.TileContent
import app.cue.launcher.data.scenario.TileSize

// How the phone learns that a condition changed while nobody looks at it. The watch shows what the
// phone last sent, so it may only show what the phone hears of in time, or knows in advance.
//
// Contract for the phone's side: a SIGNALLED state is sent as constant at its measured value, so
// every change of one has to wake the phone to send a new projection. The wake-ups (WatchWake) are
// armed only while a watch with Cue: is connected and a watch scenario needs them:
// - bt_connected: manifest receivers of BluetoothDevice.ACTION_ACL_CONNECTED and
//   ACTION_ACL_DISCONNECTED and of BluetoothA2dp and BluetoothHeadset
//   ACTION_CONNECTION_STATE_CHANGED (exempt from the implicit-broadcast limits), enabled only then;
// - ringer_mode dnd: the notification listener held bound then, sending from
//   onInterruptionFilterChanged;
// - mac_nearby, mac_locked: the Mac bridge's companion window, which reports both already;
// - calendar_event, PREDICTABLE but only as far as the calendar stays as read: a JobScheduler
//   content-URI trigger on CalendarContract, re-reading watchCalendarRange.
// charging has no such signal (the power broadcasts are not manifest-receivable since API 26), nor
// has vault_unlocked (its session ends silently at its limit and with the process).
enum class WatchSignal {

    // It happens, and the phone is woken for it.
    EVENT,

    // The clock or the calendar: known ahead, so the watch is sent the times.
    PREDICTABLE,

    // A state whose every change wakes the phone while a watch is connected.
    SIGNALLED,

    // A state that can change with no word to a phone in the background.
    UNSIGNALLED,
}

fun watchSignal(condition: Condition): WatchSignal = when (condition) {
    is Condition.InstantCondition -> WatchSignal.EVENT
    is Condition.TimeWindow, is Condition.CalendarEvent -> WatchSignal.PREDICTABLE
    is Condition.BtConnected,
    is Condition.MacNearby,
    is Condition.MacLocked,
    -> WatchSignal.SIGNALLED

    // RINGER_MODE_CHANGED reaches no receiver that can wake the phone; Do Not Disturb reaches the
    // notification listener while it is held bound.
    is Condition.RingerMode ->
        if (condition.mode == RingerModeState.DND) WatchSignal.SIGNALLED else WatchSignal.UNSIGNALLED

    is Condition.Charging,
    is Condition.VaultUnlocked,
    is Condition.Wifi,
    is Condition.AudioOutput,
    is Condition.MediaPlaying,
    is Condition.HaState,
    -> WatchSignal.UNSIGNALLED
}

sealed interface WatchBlock {

    data object LauncherWidget : WatchBlock

    data object AppWidget : WatchBlock

    // Only while the content is not picked yet: a picked large tile is a widget and says so.
    data object LargeTile : WatchBlock

    // The state starts, holds or ends the scenario, so a change the phone misses would leave the
    // watch showing what no longer holds.
    data class UnsignalledState(val type: ConditionType) : WatchBlock

    // Read when the event fires, the state would still end the tile when it turned. That is fine
    // only while the tile surely ends soon after it fires, within WATCH_GATE_MAX_MILLIS.
    data class UnsignalledGateTooLong(val type: ConditionType) : WatchBlock

    data object VaultUnlock : WatchBlock
}

val WATCH_SIZES: Set<TileSize> = setOf(TileSize.GRID_1X1, TileSize.GRID_2X2)

fun watchSupport(scenario: Scenario): List<WatchBlock> =
    watchBlocks(scenario.match, scenario.conditions, scenario.size, scenario.content)

// content is null while the builder has not got it complete yet.
fun watchBlocks(
    match: ConditionMatch,
    conditions: List<Condition>,
    size: TileSize?,
    content: TileContent?,
): List<WatchBlock> = buildList {
    when (content) {
        is TileContent.LauncherWidget -> add(WatchBlock.LauncherWidget)
        is TileContent.AppWidget -> add(WatchBlock.AppWidget)
        is TileContent.Template -> if (content.items.any(::unlocksVault)) add(WatchBlock.VaultUnlock)

        null -> if (size != null && size !in WATCH_SIZES) add(WatchBlock.LargeTile)
    }
    addAll(conditionBlocks(match, conditions))
}.distinct()

// Under ALL a single event is what starts the scenario, and the states only gate it: they are read
// once when it fires, which works for every state, and end the tile if they turn while it shows.
// Under ANY, or with no event, a state starts and holds the scenario on its own.
private fun conditionBlocks(match: ConditionMatch, conditions: List<Condition>): List<WatchBlock> {
    val trigger = conditions.filterIsInstance<Condition.InstantCondition>().singleOrNull()
    val gated = match == ConditionMatch.ALL && trigger != null
    val endsInTime = trigger != null && endsWithinGateLimit(trigger)
    return conditions
        .filterIsInstance<Condition.StateCondition>()
        .filter { watchSignal(it) == WatchSignal.UNSIGNALLED }
        .mapNotNull { state ->
            val type = unsignalledType(state)
            when {
                gated && endsInTime -> null
                gated -> WatchBlock.UnsignalledGateTooLong(type)
                else -> WatchBlock.UnsignalledState(type)
            }
        }
}

// How long an unsignalled gate may go unchecked on the watch after the event it let through.
const val WATCH_GATE_MAX_MILLIS = 15 * 60_000L

fun endsWithinGateLimit(trigger: Condition.InstantCondition): Boolean =
    longestShowMillis(trigger)?.let { it <= WATCH_GATE_MAX_MILLIS } == true

private fun unsignalledType(state: Condition.StateCondition): ConditionType = when (state) {
    is Condition.Wifi -> ConditionType.WIFI
    is Condition.AudioOutput -> ConditionType.AUDIO_OUTPUT
    is Condition.MediaPlaying -> ConditionType.MEDIA_PLAYING
    is Condition.HaState -> ConditionType.HA_STATE
    is Condition.RingerMode -> ConditionType.RINGER_MODE
    is Condition.TimeWindow -> ConditionType.TIME_WINDOW
    is Condition.CalendarEvent -> ConditionType.CALENDAR_EVENT
    is Condition.BtConnected -> ConditionType.BT_CONNECTED
    is Condition.Charging -> ConditionType.CHARGING
    is Condition.MacNearby -> ConditionType.MAC_NEARBY
    is Condition.MacLocked -> ConditionType.MAC_LOCKED
    is Condition.VaultUnlocked -> ConditionType.VAULT_UNLOCKED
}

private fun unlocksVault(item: TemplateItem): Boolean =
    item.actions.any { (it as? TapAction.SystemAction)?.action == SystemActionType.VAULT_UNLOCK }

// Where a tap on the watch runs the action.
enum class WatchRun {

    // On the phone, which needs neither its screen nor the user there.
    ON_PHONE,

    // On the phone's screen, which the watch asks the user to look at.
    PHONE_SCREEN,

    // On the watch when an app there takes it, otherwise on the phone's screen; decided at the tap.
    WATCH_FIRST,

    // Never from the watch.
    NEVER,
}

@Suppress("CyclomaticComplexMethod")
fun watchRun(action: TapAction): WatchRun = when (action) {
    // Another profile exists on the phone only.
    is TapAction.App -> if (action.profile == null) WatchRun.WATCH_FIRST else WatchRun.PHONE_SCREEN
    is TapAction.DeepLink -> WatchRun.WATCH_FIRST

    // Bound to what is installed on the phone.
    is TapAction.Shortcut, is TapAction.Capability, is TapAction.ActivityLaunch -> WatchRun.PHONE_SCREEN
    is TapAction.HaAction -> WatchRun.ON_PHONE
    is TapAction.SystemAction -> when (action.action) {
        SystemActionType.RINGER_SILENT,
        SystemActionType.RINGER_VIBRATE,
        SystemActionType.RINGER_NORMAL,
        SystemActionType.DND_ON,
        SystemActionType.DND_OFF,
        SystemActionType.FLASHLIGHT,
        SystemActionType.MAC_LOCK,
        -> WatchRun.ON_PHONE

        // The phone reads its location only on screen, never in the background; the watch reads its
        // own instead where it can (watchReadsPlace).
        SystemActionType.REMEMBER_PLACE -> WatchRun.PHONE_SCREEN

        // From the watch the toggle only locks, as the vault's state never reaches the wrist.
        SystemActionType.VAULT_LOCK,
        SystemActionType.VAULT_TOGGLE,
        -> WatchRun.ON_PHONE

        // The saved place opens in the watch's maps when it has them.
        SystemActionType.SHOW_PLACE -> WatchRun.WATCH_FIRST

        SystemActionType.TV_REMOTE,
        SystemActionType.PANEL_VOLUME,
        SystemActionType.PANEL_INTERNET,
        SystemActionType.PANEL_WIFI,
        SystemActionType.PANEL_NFC,
        SystemActionType.OPEN_SETTINGS,
        SystemActionType.OPEN_READER,
        -> WatchRun.PHONE_SCREEN

        SystemActionType.VAULT_UNLOCK -> WatchRun.NEVER
    }
}

// Several actions run in their order on the phone, so only a single one can open on the watch.
fun watchRun(actions: List<TapAction>): WatchRun {
    val runs = actions.map(::watchRun)
    return when {
        WatchRun.NEVER in runs -> WatchRun.NEVER
        runs.size == 1 -> runs.single()
        runs.any { it != WatchRun.ON_PHONE } -> WatchRun.PHONE_SCREEN
        else -> WatchRun.ON_PHONE
    }
}

// What asks for a fingerprint on the phone asks for a confirming gesture on the watch.
fun watchProtected(action: TapAction): Boolean = action is TapAction.HaAction && action.confirm
