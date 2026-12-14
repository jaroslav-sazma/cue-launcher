package app.cue.launcher.wearcontract

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaceFixTest {

    private val start = 1_000_000L

    private fun fix(accuracy: Float?, at: Long = start + 1_000L, latitude: Double = 50.08) =
        FixReading(latitude = latitude, longitude = 14.42, accuracyMeters = accuracy, elapsedRealtimeMillis = at)

    @Test
    fun `the tightest fix is kept, and a rougher one that comes later does not replace it`() {
        val search = FixSearch(start)

        assertFalse(search.offer(fix(400f)))
        assertFalse(search.offer(fix(35f, latitude = 50.09)))
        assertFalse(search.offer(fix(80f, latitude = 50.10)))

        assertEquals(fix(35f, latitude = 50.09), search.best)
        assertEquals(FixProgress(accuracyMeters = 35, usable = true), search.progress)
    }

    @Test
    fun `a fix as tight as a satellite fix under open sky ends the search at once`() {
        val search = FixSearch(start)

        assertFalse(search.offer(fix(PlaceFixLimits.PRECISE_METERS + 0.5f)))
        assertTrue(search.offer(fix(PlaceFixLimits.PRECISE_METERS)))
        assertTrue(search.precise)
        assertEquals(FixOutcome.Found(fix(PlaceFixLimits.PRECISE_METERS)), search.outcome())
    }

    @Test
    fun `an equally tight fix replaces the held one, being the newer`() {
        val search = FixSearch(start)

        search.offer(fix(20f, at = start + 1_000L))
        search.offer(fix(20f, at = start + 2_000L, latitude = 50.09))

        assertEquals(start + 2_000L, search.best?.elapsedRealtimeMillis)
    }

    @Test
    fun `a fix taken before the search, however tight, never counts`() {
        val search = FixSearch(start)

        assertFalse(search.offer(fix(3f, at = start - 1L)))
        assertNull(search.best)
        assertEquals(FixOutcome.NotFound, search.outcome())

        assertFalse(search.offer(fix(30f, at = start)))
        assertEquals(start, search.best?.elapsedRealtimeMillis) { "a fix taken as the search starts counts" }
    }

    @Test
    fun `a fix that does not say how precise it is, or is no real point, never counts`() {
        val search = FixSearch(start)

        listOf(
            fix(null),
            fix(Float.NaN),
            fix(-1f),
            fix(Float.POSITIVE_INFINITY),
            fix(5f, latitude = 90.5),
            fix(5f, latitude = Double.NaN),
        ).forEach { assertFalse(search.offer(it)) { "$it" } }
        assertNull(search.best)
        assertEquals(FixProgress(accuracyMeters = null, usable = false), search.progress)
    }

    @Test
    fun `when the time runs out a usable fix is saved, and a rougher one only reported`() {
        val usable = FixSearch(start).apply { offer(fix(PlaceFixLimits.USABLE_METERS)) }
        assertEquals(FixOutcome.Found(fix(PlaceFixLimits.USABLE_METERS)), usable.outcome())
        assertTrue(usable.usable)
        assertFalse(usable.precise)

        val rough = FixSearch(start).apply { offer(fix(PlaceFixLimits.USABLE_METERS + 0.1f)) }
        assertEquals(FixOutcome.Imprecise(accuracyMeters = 51), rough.outcome())
        assertFalse(rough.usable)
        assertEquals(FixProgress(accuracyMeters = 51, usable = false), rough.progress)

        assertEquals(FixOutcome.NotFound, FixSearch(start).outcome())
    }

    private class Search(scope: TestScope, start: Long) {
        val fixes = Channel<FixReading>(Channel.UNLIMITED)
        val saveNow = Channel<Unit>(Channel.CONFLATED)
        val progress = mutableListOf<FixProgress>()
        val result = scope.async { searchFix(start, fixes, saveNow, { progress += it }) }
    }

    @Test
    fun `a search ends as soon as a precise fix comes, showing how close each fix got`() = runTest {
        val search = Search(this, start)
        search.fixes.send(fix(900f, at = start - 5_000L))
        search.fixes.send(fix(120f))
        search.fixes.send(fix(24f))
        advanceTimeBy(5_000L)
        assertFalse(search.result.isCompleted)

        search.fixes.send(fix(6f, latitude = 50.09))
        runCurrent()

        assertEquals(FixOutcome.Found(fix(6f, latitude = 50.09)), search.result.await())
        assertEquals(
            listOf(null, 120, 24, 6),
            search.progress.map { it.accuracyMeters },
        ) { "the held fix from before the tap is never shown" }
        assertEquals(5_000L, currentTime)
    }

    @Test
    fun `save now takes the best usable fix at once, and is ignored while none is usable`() = runTest {
        val search = Search(this, start)
        search.fixes.send(fix(200f))
        search.saveNow.send(Unit)
        runCurrent()
        assertFalse(search.result.isCompleted)

        search.fixes.send(fix(30f))
        runCurrent()
        search.saveNow.send(Unit)
        runCurrent()

        assertEquals(FixOutcome.Found(fix(30f)), search.result.await())
    }

    @Test
    fun `when the time runs out the best fix is saved if usable and reported if not`() = runTest {
        val usable = Search(this, start)
        usable.fixes.send(fix(42f))
        val rough = Search(this, start)
        rough.fixes.send(fix(140f))
        val none = Search(this, start)

        advanceTimeBy(PlaceFixLimits.SEARCH_MILLIS + 1L)

        assertEquals(FixOutcome.Found(fix(42f)), usable.result.await())
        assertEquals(FixOutcome.Imprecise(accuracyMeters = 140), rough.result.await())
        assertEquals(FixOutcome.NotFound, none.result.await())
    }

    private class FakeSource(private val failing: Boolean = false) : FixSource {
        var onFix: ((FixReading) -> Unit)? = null
        var started = 0
        var stopped = 0

        override fun start(onFix: (FixReading) -> Unit) {
            started++
            this.onFix = onFix
            if (failing) throw SecurityException("revoked between the check and the request")
        }

        override fun stop() {
            stopped++
        }
    }

    @Test
    fun `the updates are removed once a precise fix ends the search`() = runTest {
        val source = FakeSource()
        val result = async { searchFix(source, start, Channel(Channel.CONFLATED), {}) }
        runCurrent()
        assertEquals(0, source.stopped)

        source.onFix?.invoke(fix(4f))
        runCurrent()

        assertEquals(FixOutcome.Found(fix(4f)), result.await())
        assertEquals(1 to 1, source.started to source.stopped)
    }

    @Test
    fun `the updates are removed when the time runs out`() = runTest {
        val source = FakeSource()
        val result = async { searchFix(source, start, Channel(Channel.CONFLATED), {}) }

        advanceTimeBy(PlaceFixLimits.SEARCH_MILLIS + 1L)

        assertEquals(FixOutcome.NotFound, result.await())
        assertEquals(1, source.stopped)
    }

    @Test
    fun `the updates are removed when the search is cancelled`() = runTest {
        val source = FakeSource()
        val result = async { searchFix(source, start, Channel(Channel.CONFLATED), {}) }
        runCurrent()

        result.cancel()
        runCurrent()

        assertTrue(result.isCancelled)
        assertEquals(1, source.stopped)
    }

    @Test
    fun `the updates are removed when asking for them throws, or showing a fix does`() = runTest {
        val failing = FakeSource(failing = true)
        val refused = runCatching { searchFix(failing, start, Channel(Channel.CONFLATED), {}) }
        assertTrue(refused.exceptionOrNull() is SecurityException)
        assertEquals(1, failing.stopped)

        val source = FakeSource()
        val result = async {
            runCatching { searchFix(source, start, Channel(Channel.CONFLATED), { error("the screen is gone") }) }
        }
        runCurrent()
        source.onFix?.invoke(fix(30f))
        runCurrent()

        assertTrue(result.await().isFailure)
        assertEquals(1, source.stopped)
    }

    @Test
    fun `the accuracy is shown rounded up, never below a metre`() {
        assertEquals(11, roundedMeters(10.2f))
        assertEquals(10, roundedMeters(10f))
        assertEquals(1, roundedMeters(0f))
    }
}
