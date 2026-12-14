package app.cue.launcher.watch.place

import app.cue.launcher.watch.datalayer.TapFailure
import app.cue.launcher.watch.datalayer.TapResult
import app.cue.launcher.wearcontract.FixProgress
import app.cue.launcher.wearcontract.WatchFix
import app.cue.launcher.wearcontract.WatchPlaceRequest
import app.cue.launcher.wearcontract.WatchTap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.ReceiveChannel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PlaceSessionTest {

    private val tap = WatchTap(scenarioId = "parking", itemIndex = 0, generatedAt = 1L, itemKey = "k0")
    private val fix = WatchFix(latitude = 50.08, longitude = 14.42, accuracyMeters = 8f, fixedAt = 5L)

    private class FakeSteps(
        var access: LocationAccess = LocationAccess.PRECISE,
        val answers: MutableList<TapResult> = mutableListOf(),
        val reply: suspend (WatchPlaceRequest) -> TapResult? = { null },
        val location: suspend () -> WatchLocation = { WatchLocation.NotFound },
    ) : PlaceSteps {
        val asked = mutableListOf<WatchPlaceRequest>()
        var located = 0
        var refreshed = 0
        var progress: (FixProgress) -> Unit = {}
        var saveNow: ReceiveChannel<Unit>? = null

        override suspend fun ask(request: WatchPlaceRequest): TapResult {
            asked += request
            return reply(request) ?: answers.removeFirstOrNull() ?: TapResult.Done
        }

        override fun access(): LocationAccess = access

        override suspend fun locate(saveNow: ReceiveChannel<Unit>, onProgress: (FixProgress) -> Unit): WatchLocation {
            located++
            this.saveNow = saveNow
            progress = onProgress
            return location()
        }

        override suspend fun refreshContent() {
            refreshed++
        }
    }

    // Unconfined: each step runs at once up to its first real suspension.
    private fun session(steps: PlaceSteps) = PlaceSession(steps, tap, CoroutineScope(Dispatchers.Unconfined))

    @Test
    fun `the phone is asked before anything, and a refusal asks the wearer for nothing`() {
        val stale = TapResult.Failed(TapFailure.STALE)
        val steps = FakeSteps(access = LocationAccess.ASKABLE, answers = mutableListOf(stale))
        val session = session(steps).also { it.start() }

        assertEquals(PlaceStep.Failed(TapFailure.STALE), session.step.value)
        assertEquals(listOf(WatchPlaceRequest(scenarioId = "parking", itemIndex = 0, itemKey = "k0")), steps.asked)
        assertEquals(0, steps.located)
        assertEquals(1, steps.refreshed) { "the changed card is fetched anew" }
    }

    @Test
    fun `nothing waiting for a place says so, without fetching the content anew`() {
        val steps = FakeSteps(answers = mutableListOf(TapResult.Failed(TapFailure.PLACE_NOT_AWAITED)))
        val session = session(steps).also { it.start() }

        assertEquals(PlaceStep.Failed(TapFailure.PLACE_NOT_AWAITED), session.step.value)
        assertEquals(0, steps.located)
        assertEquals(0, steps.refreshed)
    }

    @Test
    fun `with the precise location allowed the fix goes to the phone, which saves it`() {
        val steps = FakeSteps(location = { WatchLocation.Found(fix) })
        val session = session(steps).also { it.start() }

        assertEquals(PlaceStep.Done(8), session.step.value)
        assertEquals(listOf(null, fix), steps.asked.map { it.fix })
        assertTrue(steps.asked.all { it.itemKey == "k0" })
    }

    @Test
    fun `without the location the reason comes first, and a denial says why and sends nothing`() {
        val steps = FakeSteps(access = LocationAccess.ASKABLE, location = { WatchLocation.Found(fix) })
        val session = session(steps).also { it.start() }
        assertEquals(PlaceStep.Explaining, session.step.value)

        session.permissionAnswered(answered = true)
        assertEquals(PlaceStep.Failed(TapFailure.LOCATION_DENIED), session.step.value)
        assertEquals(1, steps.asked.size)
        assertEquals(0, steps.located)
    }

    @Test
    fun `the explanation or the prompt swiped away ends the tap without a message`() {
        val declined = session(FakeSteps(access = LocationAccess.ASKABLE)).also { it.start() }
        declined.refuse()
        assertEquals(PlaceStep.Ended, declined.step.value)
        assertEquals(1, declined.ends.value)

        val swiped = session(FakeSteps(access = LocationAccess.ASKABLE)).also { it.start() }
        swiped.permissionAnswered(answered = false)
        assertEquals(PlaceStep.Ended, swiped.step.value)

        val late = session(FakeSteps(location = { WatchLocation.Found(fix) })).also { it.start() }
        late.refuse()
        assertEquals(PlaceStep.Done(8), late.step.value) { "only the explanation can be refused" }
    }

    @Test
    fun `allowed at the prompt, the place is read then`() {
        val steps = FakeSteps(access = LocationAccess.ASKABLE, location = { WatchLocation.Found(fix) })
        val session = session(steps).also { it.start() }

        steps.access = LocationAccess.PRECISE
        session.permissionAnswered(answered = true)

        assertEquals(PlaceStep.Done(8), session.step.value)
        assertEquals(fix, steps.asked.last().fix)
    }

    @Test
    fun `the approximate location alone is not enough, and only the settings can change it`() {
        val before = FakeSteps(access = LocationAccess.APPROXIMATE, location = { WatchLocation.Found(fix) })
        assertEquals(PlaceStep.NeedsSettings(approximateOnly = true), session(before).also { it.start() }.step.value)
        assertEquals(0, before.located)

        val atPrompt = FakeSteps(access = LocationAccess.ASKABLE)
        val session = session(atPrompt).also { it.start() }
        atPrompt.access = LocationAccess.APPROXIMATE
        session.permissionAnswered(answered = true)
        assertEquals(PlaceStep.NeedsSettings(approximateOnly = true), session.step.value)
        assertEquals(0, atPrompt.located)
    }

    @Test
    fun `a location refused for good skips the explanation and offers the settings`() {
        val blocked = FakeSteps(access = LocationAccess.BLOCKED)
        assertEquals(PlaceStep.NeedsSettings(approximateOnly = false), session(blocked).also { it.start() }.step.value)

        val atPrompt = FakeSteps(access = LocationAccess.ASKABLE)
        val session = session(atPrompt).also { it.start() }
        atPrompt.access = LocationAccess.BLOCKED
        session.permissionAnswered(answered = true)
        assertEquals(PlaceStep.NeedsSettings(approximateOnly = false), session.step.value)
    }

    @Test
    fun `the precise location wins, and a refusal is for good once no rationale is asked for after it`() {
        assertEquals(LocationAccess.PRECISE, locationAccessOf(true, true, refusedBefore = true, rationale = false))
        assertEquals(LocationAccess.APPROXIMATE, locationAccessOf(false, true, refusedBefore = true, rationale = false))
        assertEquals(LocationAccess.ASKABLE, locationAccessOf(false, false, refusedBefore = false, rationale = false))
        assertEquals(LocationAccess.ASKABLE, locationAccessOf(false, false, refusedBefore = true, rationale = true))
        assertEquals(LocationAccess.BLOCKED, locationAccessOf(false, false, refusedBefore = true, rationale = false))
    }

    @Test
    fun `no fix on the watch says so, and the phone gets nothing`() {
        val off = FakeSteps(location = { WatchLocation.LocationOff })
        assertEquals(PlaceStep.Failed(TapFailure.WATCH_LOCATION_OFF), session(off).also { it.start() }.step.value)
        val lost = FakeSteps(location = { WatchLocation.NotFound })
        assertEquals(PlaceStep.Failed(TapFailure.WATCH_PLACE_NOT_FOUND), session(lost).also { it.start() }.step.value)
        val rough = FakeSteps(location = { WatchLocation.Imprecise(120) })
        assertEquals(PlaceStep.Failed(TapFailure.WATCH_PLACE_IMPRECISE), session(rough).also { it.start() }.step.value)
        assertEquals(listOf(null), off.asked.map { it.fix })
        assertEquals(listOf(null), lost.asked.map { it.fix })
        assertEquals(listOf(null), rough.asked.map { it.fix })
    }

    @Test
    fun `a screen that stops while the phone is asked or the fix is read gives it up and sends nothing`() {
        val never = CompletableDeferred<WatchLocation>()
        val locating = FakeSteps(location = { never.await() })
        val session = session(locating).also { it.start() }
        assertEquals(PlaceStep.Locating(), session.step.value)
        session.stop()
        assertEquals(PlaceStep.Ended, session.step.value)
        assertEquals(1, session.ends.value)
        assertEquals(1, locating.asked.size)

        val unanswered = CompletableDeferred<TapResult>()
        val checking = FakeSteps(reply = { unanswered.await() })
        val asking = session(checking).also { it.start() }
        assertEquals(PlaceStep.Checking, asking.step.value)
        asking.stop()
        assertEquals(PlaceStep.Ended, asking.step.value)
        unanswered.complete(TapResult.Done)
        assertEquals(0, checking.located)
    }

    @Test
    fun `the search shows how close it got, passes save now on, and cancel gives it up`() {
        val never = CompletableDeferred<WatchLocation>()
        val steps = FakeSteps(location = { never.await() })
        val session = session(steps).also { it.start() }

        steps.progress(FixProgress(accuracyMeters = 34, usable = true))
        assertEquals(PlaceStep.Locating(FixProgress(accuracyMeters = 34, usable = true)), session.step.value)

        session.saveNow()
        assertNotNull(steps.saveNow?.tryReceive()?.getOrNull()) { "the search is told to take its best fix" }

        session.stop()
        assertEquals(PlaceStep.Ended, session.step.value)
        assertEquals(1, steps.asked.size) { "a search given up sends the phone nothing" }
        steps.progress(FixProgress(accuracyMeters = 5, usable = true))
        assertEquals(PlaceStep.Ended, session.step.value) { "a late fix does not bring the search back" }
    }

    @Test
    fun `the explanation and a fix on its way to the phone outlast the screen`() {
        val explaining = session(FakeSteps(access = LocationAccess.ASKABLE)).also { it.start() }
        explaining.stop()
        assertEquals(PlaceStep.Explaining, explaining.step.value) { "the system's prompt stops the screen too" }

        val saved = CompletableDeferred<TapResult>()
        val steps = FakeSteps(
            reply = { request -> if (request.fix != null) saved.await() else null },
            location = { WatchLocation.Found(fix) },
        )
        val saving = session(steps).also { it.start() }
        assertEquals(PlaceStep.Saving, saving.step.value)
        saving.stop()
        assertEquals(PlaceStep.Saving, saving.step.value)
        saved.complete(TapResult.Done)
        assertEquals(PlaceStep.Done(8), saving.step.value)
        assertEquals(0, saving.ends.value)
    }

    @Test
    fun `a phone that fails to save says why`() {
        val steps = FakeSteps(
            answers = mutableListOf(TapResult.Done, TapResult.Failed(TapFailure.UNAVAILABLE)),
            location = { WatchLocation.Found(fix) },
        )
        val session = session(steps).also { it.start() }

        assertEquals(PlaceStep.Failed(TapFailure.UNAVAILABLE), session.step.value)
        assertEquals(1, steps.refreshed)
    }
}
