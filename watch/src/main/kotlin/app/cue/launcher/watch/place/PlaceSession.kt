package app.cue.launcher.watch.place

import app.cue.launcher.watch.datalayer.TapFailure
import app.cue.launcher.watch.datalayer.TapResult
import app.cue.launcher.wearcontract.WatchPlaceRequest
import app.cue.launcher.wearcontract.WatchTap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface PlaceStep {

    // Asking the phone whether it would take a place for the item now.
    data object Checking : PlaceStep

    // Explaining why the watch asks for its location, before the system's prompt.
    data object Explaining : PlaceStep

    // Only the watch's settings can help: the location refused for good, or the approximate one
    // alone allowed.
    data class NeedsSettings(val approximateOnly: Boolean) : PlaceStep

    data object Locating : PlaceStep

    data object Saving : PlaceStep

    data object Done : PlaceStep

    data class Failed(val reason: TapFailure) : PlaceStep

    data object Ended : PlaceStep
}

enum class LocationAccess { PRECISE, APPROXIMATE, ASKABLE, BLOCKED }

// The system answers a prompt for a permission refused for good at once, without showing it, and
// says so only by no longer asking for a rationale once it has been refused before.
fun locationAccessOf(precise: Boolean, approximate: Boolean, refusedBefore: Boolean, rationale: Boolean) = when {
    precise -> LocationAccess.PRECISE
    approximate -> LocationAccess.APPROXIMATE
    refusedBefore && !rationale -> LocationAccess.BLOCKED
    else -> LocationAccess.ASKABLE
}

// What remembering the place needs of the watch and of the phone.
interface PlaceSteps {

    suspend fun ask(request: WatchPlaceRequest): TapResult

    fun access(): LocationAccess

    suspend fun locate(): WatchLocation

    suspend fun refreshContent()
}

// One tap on an item that remembers the place, from the phone's check to the dialog that ends it.
// The phone is asked first, so nothing is asked of the wearer, and no fix waited for, when the phone
// would not take the place; the location is asked for only then, with the reason shown first. The
// fix is given up when the screen stops, as the phone's own tile gives it up; once it is in, the
// place goes to the phone whatever the screen does.
class PlaceSession(
    private val steps: PlaceSteps,
    private val tap: WatchTap,
    private val scope: CoroutineScope,
) {

    private val state = MutableStateFlow<PlaceStep>(PlaceStep.Checking)
    val step: StateFlow<PlaceStep> = state.asStateFlow()

    private val ended = MutableStateFlow(0)
    val ends: StateFlow<Int> = ended.asStateFlow()

    private var job: Job? = null

    private val request =
        WatchPlaceRequest(scenarioId = tap.scenarioId, itemIndex = tap.itemIndex, itemKey = tap.itemKey)

    fun start() {
        job = scope.launch {
            when (val checked = steps.ask(request)) {
                TapResult.Done -> when (val access = steps.access()) {
                    LocationAccess.PRECISE -> locate()
                    LocationAccess.ASKABLE -> state.value = PlaceStep.Explaining
                    else -> state.value = settingsFor(access)
                }
                else -> fail(checked)
            }
        }
    }

    // After the system's prompt. A prompt swiped away answers nothing, and ends the tap quietly.
    fun permissionAnswered(answered: Boolean) {
        if (state.value != PlaceStep.Explaining) return
        if (!answered) return dismiss()
        when (val access = steps.access()) {
            LocationAccess.PRECISE -> job = scope.launch { locate() }
            LocationAccess.ASKABLE -> state.value = PlaceStep.Failed(TapFailure.LOCATION_DENIED)
            else -> state.value = settingsFor(access)
        }
    }

    // The explanation turned down: the wearer said no, which needs no message.
    fun refuse() {
        if (state.value == PlaceStep.Explaining) dismiss()
    }

    fun dismiss() {
        state.value = PlaceStep.Ended
        ended.value++
    }

    // The screen stopped: a check or a fix still under way is given up, and the session ends.
    fun stop() {
        if (state.value != PlaceStep.Checking && state.value != PlaceStep.Locating) return
        job?.cancel()
        dismiss()
    }

    private fun settingsFor(access: LocationAccess) =
        PlaceStep.NeedsSettings(approximateOnly = access == LocationAccess.APPROXIMATE)

    private suspend fun locate() {
        state.value = PlaceStep.Locating
        when (val location = steps.locate()) {
            is WatchLocation.Found -> save(location)
            WatchLocation.PermissionMissing -> state.value = PlaceStep.Failed(TapFailure.LOCATION_DENIED)
            WatchLocation.LocationOff -> state.value = PlaceStep.Failed(TapFailure.WATCH_LOCATION_OFF)
            WatchLocation.NotFound -> state.value = PlaceStep.Failed(TapFailure.WATCH_PLACE_NOT_FOUND)
            WatchLocation.Imprecise -> state.value = PlaceStep.Failed(TapFailure.WATCH_PLACE_IMPRECISE)
        }
    }

    private suspend fun save(location: WatchLocation.Found) {
        state.value = PlaceStep.Saving
        val result = withContext(NonCancellable) { steps.ask(request.copy(fix = location.fix)) }
        if (result == TapResult.Done) state.value = PlaceStep.Done else fail(result)
    }

    // An item the phone changed or no longer shows: the content comes anew while the dialog says so.
    private suspend fun fail(result: TapResult) {
        val reason = (result as? TapResult.Failed)?.reason ?: TapFailure.UNAVAILABLE
        state.value = PlaceStep.Failed(reason)
        if (reason == TapFailure.STALE || reason == TapFailure.UNAVAILABLE) steps.refreshContent()
    }
}
