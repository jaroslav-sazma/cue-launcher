package app.cue.launcher.designsystem.glyph

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class GlyphIndexMemoTest {

    @Test
    fun `the index is read once and then kept`() = runBlocking {
        val memo = GlyphIndexMemo()
        val glyphs = parseMdiGlyphs(sequenceOf("gate F0299"))
        val reads = AtomicInteger()

        assertNull(memo.loaded)
        val first = memo.get { reads.incrementAndGet(); glyphs }
        val second = memo.get { reads.incrementAndGet(); MdiGlyphs.EMPTY }

        assertSame(glyphs, first)
        assertSame(glyphs, second)
        assertSame(glyphs, memo.loaded)
        assertEquals(1, reads.get())
    }

    @Test
    fun `callers at once share the one read`() = runBlocking {
        val memo = GlyphIndexMemo()
        val glyphs = parseMdiGlyphs(sequenceOf("gate F0299"))
        val reads = AtomicInteger()
        val reading = CountDownLatch(1)
        val release = CountDownLatch(1)

        val callers = List(CALLERS) {
            async(Dispatchers.Default) {
                memo.get {
                    reads.incrementAndGet()
                    reading.countDown()
                    release.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    glyphs
                }
            }
        }
        assertTrue(reading.await(TIMEOUT_SECONDS, TimeUnit.SECONDS))
        release.countDown()
        val results = withTimeout(TimeUnit.SECONDS.toMillis(TIMEOUT_SECONDS)) { callers.awaitAll() }

        assertTrue(results.all { it === glyphs })
        assertEquals(1, reads.get())
    }

    @Test
    fun `a failed read gives the empty index and is tried again`() = runBlocking {
        val memo = GlyphIndexMemo()
        val glyphs = parseMdiGlyphs(sequenceOf("gate F0299"))

        assertSame(MdiGlyphs.EMPTY, memo.get { null })
        assertNull(memo.loaded)
        assertSame(glyphs, memo.get { glyphs })
    }

    @Test
    fun `a caller cancelled during the read leaves its result for the next`() = runBlocking {
        val memo = GlyphIndexMemo()
        val glyphs = parseMdiGlyphs(sequenceOf("gate F0299"))
        val reading = CountDownLatch(1)
        val release = CountDownLatch(1)
        val done = CompletableDeferred<Unit>()

        val caller = async(Dispatchers.Default) {
            memo.get {
                reading.countDown()
                release.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                glyphs.also { done.complete(Unit) }
            }
        }
        assertTrue(reading.await(TIMEOUT_SECONDS, TimeUnit.SECONDS))
        caller.cancel()
        release.countDown()
        withTimeout(TimeUnit.SECONDS.toMillis(TIMEOUT_SECONDS)) { done.await() }

        assertSame(glyphs, memo.get { MdiGlyphs.EMPTY })
    }
}

private const val CALLERS = 8
private const val TIMEOUT_SECONDS = 5L
