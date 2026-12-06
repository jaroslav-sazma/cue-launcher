package app.cue.launcher.tv.news

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NewsWorkTest {

    @Test
    fun `a done refresh succeeds and leaves the key alone`() = runTest {
        var marked = 0

        val result = newsWorkResultOf(RefreshOutcome.Done(requests = 1, shows = 3), runAttemptCount = 0) { marked++ }

        assertEquals(NewsWorkResult.Success, result)
        assertEquals(0, marked)
    }

    @Test
    fun `a run without a catalogue country succeeds, to try again once one is chosen`() = runTest {
        var marked = 0

        val result = newsWorkResultOf(RefreshOutcome.NoCountry, runAttemptCount = 0) { marked++ }

        assertEquals(NewsWorkResult.Success, result)
        assertEquals(0, marked)
    }

    @Test
    fun `a rejected key is marked so and the run fails without a retry`() = runTest {
        var marked = 0

        val result = newsWorkResultOf(RefreshOutcome.KeyRejected, runAttemptCount = 0) { marked++ }

        assertEquals(NewsWorkResult.Failure, result)
        assertEquals(1, marked)
    }

    @Test
    fun `a spent quota fails without a retry and leaves the key alone`() = runTest {
        var marked = 0

        val result = newsWorkResultOf(RefreshOutcome.QuotaExceeded, runAttemptCount = 0) { marked++ }

        assertEquals(NewsWorkResult.Failure, result)
        assertEquals(0, marked)
    }

    @Test
    fun `a transient failure is retried three times, then the run fails`() = runTest {
        val results = (0..3).map { attempt -> newsWorkResultOf(RefreshOutcome.Failed, attempt) {} }

        assertEquals(
            listOf(NewsWorkResult.Retry, NewsWorkResult.Retry, NewsWorkResult.Retry, NewsWorkResult.Failure),
            results,
        )
    }

    @Test
    fun `a refused request is retried, by then over a list asked for again`() = runTest {
        assertEquals(NewsWorkResult.Retry, newsWorkResultOf(RefreshOutcome.Refused, runAttemptCount = 0) {})
    }

    @Test
    fun `a cache never filled asks for the refresh at once, a filled one waits for the daily run`() {
        assertTrue(shouldCatchUp(neverFetched = true, lastTryMillis = null, nowMillis = NOW))
        assertFalse(shouldCatchUp(neverFetched = false, lastTryMillis = null, nowMillis = NOW))
    }

    @Test
    fun `a cache that stays empty asks again only after an hour`() {
        assertFalse(shouldCatchUp(neverFetched = true, lastTryMillis = NOW, nowMillis = NOW))
        assertFalse(shouldCatchUp(neverFetched = true, lastTryMillis = NOW, nowMillis = NOW + CATCH_UP_GAP_MILLIS - 1))
        assertTrue(shouldCatchUp(neverFetched = true, lastTryMillis = NOW, nowMillis = NOW + CATCH_UP_GAP_MILLIS))
    }

    @Test
    fun `a clock set back counts as just now`() {
        assertFalse(shouldCatchUp(neverFetched = true, lastTryMillis = NOW, nowMillis = NOW - CATCH_UP_GAP_MILLIS * 2))
    }

    private companion object {
        const val NOW = 1_764_939_600_000L
    }
}
