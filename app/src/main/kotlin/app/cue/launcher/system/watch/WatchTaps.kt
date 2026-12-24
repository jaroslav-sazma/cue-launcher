package app.cue.launcher.system.watch

import android.os.SystemClock
import android.util.Log
import app.cue.launcher.data.scenario.SystemActionType
import app.cue.launcher.data.scenario.TapAction
import app.cue.launcher.engine.ConditionMonitor
import app.cue.launcher.engine.WallClock
import app.cue.launcher.engine.WatchEntry
import app.cue.launcher.engine.WatchItem
import app.cue.launcher.engine.WatchRun
import app.cue.launcher.engine.watchItemKey
import app.cue.launcher.engine.watchReadsPlace
import app.cue.launcher.system.ActionExecutor
import app.cue.launcher.system.ActionOutcome
import app.cue.launcher.system.PlaceReading
import app.cue.launcher.wearcontract.WatchFix
import app.cue.launcher.wearcontract.WatchOpenReply
import app.cue.launcher.wearcontract.WatchPlaceRequest
import app.cue.launcher.wearcontract.WatchTap
import app.cue.launcher.wearcontract.WatchTapResult
import app.cue.launcher.wearcontract.isImpreciseAt
import app.cue.launcher.wearcontract.isPlausibleAt
import app.cue.launcher.wearcontract.roundedMeters
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import java.security.SecureRandom
import java.util.Base64

// A watch's tap runs what the phone's own scenario holds at that item, now: the watch names the item,
// never an action, and an item that changed since the watch drew it, or a scenario that no longer
// shows on the watch, runs nothing. What is logged is the kind of the answer, never the actions.
@SingleIn(AppScope::class)
@Inject
class WatchTaps(
    private val mirror: WatchMirror,
    private val executor: ActionExecutor,
    private val conditionMonitor: ConditionMonitor,
    private val clock: WallClock,
) {

    private val tokens = WatchOpenTokens()

    // WearPaths.TAP: run headless, within the listener's step.
    suspend fun tap(tap: WatchTap): WatchTapResult {
        val plan = headlessPlan(mirror.entryNow(tap.scenarioId), tap)
        val result = when (plan) {
            is WatchTapPlan.Refuse -> plan.result
            is WatchTapPlan.Run -> tapResultOf(executor.perform(plan.actions, confirmedOnWatch = plan.confirmed))
        }
        Log.i(WATCH_TAG, "Tap from the watch: ${plan.logged()}, $result")
        return result
    }

    // WearPaths.PLACE: the place the watch read for an item that remembers it, or only the question
    // whether the phone would take one now. Logged without the place.
    suspend fun place(request: WatchPlaceRequest): WatchTapResult {
        val plan = placePlan(mirror.entryNow(request.scenarioId), request)
        val result = answerPlace(
            plan = plan,
            fix = request.fix,
            now = clock.nowMillis(),
            awaitsPlace = conditionMonitor::awaitsPlace,
            perform = { actions, found -> executor.perform(actions, placeFromWatch = found) },
            performed = { mirror.publish(WatchTrigger.STEP) },
        )
        val kind = if (request.fix == null) "check" else "fix"
        Log.i(WATCH_TAG, "Place from the watch: $kind, ${plan.logged()}, $result")
        return result
    }

    // WearPaths.OPEN_TOKEN: a link for the phone's screen, bound to the item as the watch drew it.
    suspend fun openToken(tap: WatchTap): WatchOpenReply {
        val plan = screenPlan(mirror.entryNow(tap.scenarioId), tap.itemIndex, tap.itemKey)
        Log.i(WATCH_TAG, "Link for the phone's screen: ${plan.logged()}")
        return when (plan) {
            is WatchTapPlan.Refuse -> WatchOpenReply(result = plan.result)
            is WatchTapPlan.Run -> WatchOpenReply(
                result = WatchTapResult.OK,
                token = tokens.issue(WatchOpenItem(tap.scenarioId, tap.itemIndex, tap.itemKey)),
            )
        }
    }

    // Spends the token at once, whatever follows: null when it is unknown, used or expired.
    fun redeem(token: String): WatchOpen? = tokens.redeem(token)

    // On the phone's screen, as a tap on the home screen would, fingerprint prompt included. Null when
    // the item changed or no longer shows by now: then nothing runs.
    suspend fun runOnScreen(item: WatchOpenItem): ActionOutcome? {
        val plan = screenPlan(mirror.entryNow(item.scenarioId), item.itemIndex, item.itemKey)
        val outcome = (plan as? WatchTapPlan.Run)?.let { executor.perform(it.actions) }
        Log.i(WATCH_TAG, "Open on the phone: ${plan.logged()}, $outcome")
        return outcome
    }
}

data class WatchOpenItem(val scenarioId: String, val itemIndex: Int, val itemKey: String?)

// A redeemed token still bounds the wait for the unlock and the screen: its expiry is on the elapsed
// clock, which the activity reads too.
data class WatchOpen(val item: WatchOpenItem, val expiresAt: Long) {
    fun remainingMillis(nowElapsed: Long): Long = (expiresAt - nowElapsed).coerceAtLeast(0L)
}

sealed interface WatchTapPlan {

    data class Run(val actions: List<TapAction>, val confirmed: Boolean = false) : WatchTapPlan

    data class Refuse(val result: WatchTapResult) : WatchTapPlan
}

private fun WatchTapPlan.logged(): String = when (this) {
    is WatchTapPlan.Run -> if (confirmed) "run, confirmed on the watch" else "run"
    is WatchTapPlan.Refuse -> "refused"
}

// Only what needs neither the phone's screen nor the user there; a protected item only with the
// watch's confirmation, which then stands in for the fingerprint.
fun headlessPlan(entry: WatchEntry?, tap: WatchTap): WatchTapPlan =
    checked(entry, tap.itemIndex, tap.itemKey) { item ->
        when {
            item.run != WatchRun.ON_PHONE -> WatchTapPlan.Refuse(WatchTapResult.PHONE_SCREEN)
            item.protected && !tap.confirmed -> WatchTapPlan.Refuse(WatchTapResult.CONFIRM)
            else -> WatchTapPlan.Run(item.actions, confirmed = item.protected)
        }
    }

// Only what the watch sends to the phone's screen: what the watch could not open itself, and what
// needs the screen anyway. Remembering the place reads the phone's location, which the phone does only
// for a tap on its own screen, so the user does it in Cue: there; the watch reads its own location
// instead where the item lets it (placePlan).
fun screenPlan(entry: WatchEntry?, itemIndex: Int, itemKey: String?): WatchTapPlan =
    checked(entry, itemIndex, itemKey) { item ->
        when {
            item.actions.any(::remembersPlace) -> WatchTapPlan.Refuse(WatchTapResult.OPEN_PHONE)
            item.run == WatchRun.PHONE_SCREEN || item.run == WatchRun.WATCH_FIRST -> WatchTapPlan.Run(item.actions)
            else -> WatchTapPlan.Refuse(WatchTapResult.UNAVAILABLE)
        }
    }

// Only an item whose place the watch reads itself; the phone checks it as it checks a tap.
fun placePlan(entry: WatchEntry?, request: WatchPlaceRequest): WatchTapPlan =
    checked(entry, request.itemIndex, request.itemKey) { item ->
        if (watchReadsPlace(item.actions)) {
            WatchTapPlan.Run(item.actions)
        } else {
            WatchTapPlan.Refuse(WatchTapResult.UNAVAILABLE)
        }
    }

// Without a scenario waiting for a place there is nothing to save it for, which the watch learns
// before it reads one. A fix is saved as the phone's own reading would be, then the item's other
// actions run in their order. Once they ran, performed puts the content: the item that remembered the
// place gives way to the one that shows it, and with the home screen stopped nothing else would.
@Suppress("LongParameterList")
suspend fun answerPlace(
    plan: WatchTapPlan,
    fix: WatchFix?,
    now: Long,
    awaitsPlace: suspend () -> Boolean,
    perform: suspend (List<TapAction>, PlaceReading.Found) -> ActionOutcome,
    performed: suspend () -> Unit,
): WatchTapResult = when (plan) {
    is WatchTapPlan.Refuse -> plan.result
    is WatchTapPlan.Run -> when {
        !awaitsPlace() -> WatchTapResult.PLACE_NOT_AWAITED
        fix == null -> WatchTapResult.OK
        fix.isImpreciseAt(now) -> WatchTapResult.PLACE_NOT_FOUND
        !fix.isPlausibleAt(now) -> WatchTapResult.FAILED
        else -> {
            val accuracy = fix.accuracyMeters?.let(::roundedMeters)
            val outcome = perform(plan.actions, PlaceReading.Found(fix.latitude, fix.longitude, accuracy))
            performed()
            tapResultOf(outcome)
        }
    }
}

// A tap without a key, or with another one than the phone's item has now, was made on a card the
// phone has changed since: a label edited, the items reordered, a value of a new trigger.
private inline fun checked(
    entry: WatchEntry?,
    index: Int,
    key: String?,
    plan: (WatchItem) -> WatchTapPlan,
): WatchTapPlan {
    val item = entry?.items?.getOrNull(index)
    return when {
        entry == null -> WatchTapPlan.Refuse(WatchTapResult.UNAVAILABLE)
        item == null || key != watchItemKey(entry.scenarioId, item) -> WatchTapPlan.Refuse(WatchTapResult.STALE)
        !runnable(item) -> WatchTapPlan.Refuse(WatchTapResult.UNAVAILABLE)
        else -> plan(item)
    }
}

// The projection never offers the vault's unlock to the watch; this holds even if it did.
private fun runnable(item: WatchItem): Boolean =
    item.enabled && item.run != WatchRun.NEVER && item.actions.isNotEmpty() && item.actions.none(::unlocksVault)

private fun unlocksVault(action: TapAction): Boolean =
    action is TapAction.SystemAction && action.action == SystemActionType.VAULT_UNLOCK

private fun remembersPlace(action: TapAction): Boolean =
    action is TapAction.SystemAction && action.action == SystemActionType.REMEMBER_PLACE

// What needs the user on the phone says so; the rest names what failed.
@Suppress("CyclomaticComplexMethod")
fun tapResultOf(outcome: ActionOutcome): WatchTapResult = when (outcome) {
    ActionOutcome.DONE -> WatchTapResult.OK
    ActionOutcome.TARGET_MISSING, ActionOutcome.GOOGLE_TV_MISSING, ActionOutcome.READER_OFF ->
        WatchTapResult.TARGET_MISSING
    ActionOutcome.PERMISSION_REQUIRED,
    ActionOutcome.LOCATION_PERMISSION_REQUIRED,
    ActionOutcome.HA_LOCAL_NETWORK,
    ActionOutcome.MAC_LOCAL_NETWORK,
    ActionOutcome.VAULT_SETTINGS,
    ActionOutcome.CONFIRMATION_DISMISSED,
    ActionOutcome.CONFIRMATION_UNAVAILABLE,
    ActionOutcome.WORK_PAUSED,
    -> WatchTapResult.OPEN_PHONE
    ActionOutcome.HA_NOT_CONFIGURED -> WatchTapResult.HA_NOT_CONFIGURED
    ActionOutcome.HA_UNREACHABLE -> WatchTapResult.HA_UNREACHABLE
    ActionOutcome.HA_REJECTED -> WatchTapResult.HA_REJECTED
    ActionOutcome.HA_TIMEOUT -> WatchTapResult.HA_TIMEOUT
    ActionOutcome.MAC_NOT_PAIRED -> WatchTapResult.MAC_NOT_PAIRED
    ActionOutcome.MAC_UNREACHABLE -> WatchTapResult.MAC_UNREACHABLE
    ActionOutcome.LOCATION_OFF -> WatchTapResult.LOCATION_OFF
    ActionOutcome.PLACE_NOT_FOUND, ActionOutcome.PLACE_IMPRECISE -> WatchTapResult.PLACE_NOT_FOUND
    ActionOutcome.PLACE_NOT_AWAITED -> WatchTapResult.PLACE_NOT_AWAITED
    ActionOutcome.NO_PLACE, ActionOutcome.NOTIFICATION_GONE -> WatchTapResult.UNAVAILABLE
    ActionOutcome.FAILED -> WatchTapResult.FAILED
}

// The links the watch has the phone open, each good for one use within a minute, held in memory
// only: a process that died forgets them, and the user taps again.
class WatchOpenTokens(
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val random: SecureRandom = SecureRandom(),
) {

    private val issued = LinkedHashMap<String, WatchOpen>()

    @Synchronized
    fun issue(item: WatchOpenItem): String {
        val now = clock()
        issued.entries.removeAll { it.value.expiresAt <= now }
        while (issued.size >= MAX_OUTSTANDING) issued.remove(issued.keys.first())
        val bytes = ByteArray(TOKEN_BYTES).also(random::nextBytes)
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        issued[token] = WatchOpen(item, now + TTL_MILLIS)
        return token
    }

    @Synchronized
    fun redeem(token: String): WatchOpen? = issued.remove(token)?.takeIf { clock() < it.expiresAt }

    companion object {
        const val TTL_MILLIS = 60_000L
        private const val TOKEN_BYTES = 16
        private const val MAX_OUTSTANDING = 8
    }
}
