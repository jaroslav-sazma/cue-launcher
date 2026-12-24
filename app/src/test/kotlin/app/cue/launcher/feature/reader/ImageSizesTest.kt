package app.cue.launcher.feature.reader

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ImageSizesTest {

    private val read = mutableListOf<String>()

    private val saved = mutableListOf<Saved>()

    private var cached: (String) -> Pair<Int, Int>? = { WIDE }

    private var block: CompletableDeferred<Unit>? = null

    @Test
    fun `a thumbnail is measured once, and again when its article's thumbnail changes`() = runTest {
        val screen = FakeScreen(UnconfinedTestDispatcher(testScheduler)).also { it.start() }
        val sizes = sizesOn(screen)

        sizes.shown(1, A)
        sizes.shown(1, A)
        sizes.shown(1, B)
        sizes.shown(1, B)

        assertEquals(listOf(A, B), read)
        assertEquals(listOf(Saved(1, A), Saved(1, B)), saved)
    }

    @Test
    fun `a thumbnail shown before the start is measured by the start, inside the screen's scope`() = runTest {
        val screen = FakeScreen(UnconfinedTestDispatcher(testScheduler))
        val sizes = sizesOn(screen)

        sizes.shown(1, A)
        sizes.shown(2, B)
        assertTrue(read.isEmpty())

        screen.start()

        assertEquals(listOf(Saved(1, A), Saved(2, B)), saved)
        assertEquals(2, screen.ran)
    }

    @Test
    fun `only the latest waiting thumbnails are kept, and a dropped one is measured when it shows again`() = runTest {
        val screen = FakeScreen(UnconfinedTestDispatcher(testScheduler))
        val sizes = sizesOn(screen)

        (0L..ImageSizes.PENDING).forEach { sizes.shown(it, "$A$it") }
        screen.start()

        assertEquals((1L..ImageSizes.PENDING).map { Saved(it, "$A$it") }, saved)
        sizes.shown(0, "${A}0")
        assertEquals(Saved(0, "${A}0"), saved.last())
    }

    @Test
    fun `a measurement the stop cuts short runs again with the next start`() = runTest {
        val screen = FakeScreen(UnconfinedTestDispatcher(testScheduler)).also { it.start() }
        val sizes = sizesOn(screen)
        block = CompletableDeferred()

        sizes.shown(1, A)
        screen.stop()
        testScheduler.advanceUntilIdle()
        assertTrue(saved.isEmpty())
        block = null
        screen.start()

        assertEquals(listOf(Saved(1, A)), saved)
    }

    @Test
    fun `a thumbnail the cache does not hold yet is read again when it shows again`() = runTest {
        val screen = FakeScreen(UnconfinedTestDispatcher(testScheduler)).also { it.start() }
        val sizes = sizesOn(screen)
        cached = { null }

        sizes.shown(1, A)
        cached = { WIDE }
        sizes.shown(1, A)

        assertEquals(listOf(A, A), read)
        assertEquals(listOf(Saved(1, A)), saved)
    }

    private fun sizesOn(screen: FakeScreen) = ImageSizes(
        sizeOf = { url -> read.add(url).let { cached(url) } },
        save = { articleId, url, _, _ ->
            block?.await()
            saved.add(Saved(articleId, url))
        },
        screen = screen,
    )

    private data class Saved(val articleId: Long, val url: String)

    private class FakeScreen(private val dispatcher: CoroutineDispatcher) : ScreenTasks {

        private var scope: CoroutineScope? = null

        private val actions = mutableListOf<() -> Unit>()

        var ran = 0

        override fun onScreen(block: suspend CoroutineScope.() -> Unit): Job? = scope?.launch {
            ran++
            block()
        }

        override fun afterStart(action: () -> Unit) {
            actions.add(action)
        }

        fun start() {
            scope = CoroutineScope(SupervisorJob() + dispatcher)
            actions.forEach { it() }
        }

        fun stop() {
            scope?.cancel()
            scope = null
        }
    }

    private companion object {

        const val A = "https://img.example/a.jpg"

        const val B = "https://img.example/b.jpg"

        val WIDE = 1280 to 720
    }
}
