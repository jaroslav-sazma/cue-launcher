package app.cue.launcher.watch.stack

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class TraceInTurnTest {

    private val executor: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "Tracing") }

    private val tracing: ExecutorCoroutineDispatcher = executor.asCoroutineDispatcher()

    @AfterEach
    fun close() = tracing.close()

    @Test
    fun `every glyph is traced from the top down on the tracing thread`() = runBlocking {
        val thread = executor.submit<Thread> { Thread.currentThread() }.get()
        val traced = mutableListOf<Pair<String, Thread>>()

        withContext(tracing) {
            traceInTurn(listOf("lights", "garage", "flashlight")) { traced += it to Thread.currentThread() }
        }

        assertEquals(listOf("lights", "garage", "flashlight").map { it to thread }, traced)
    }

    @Test
    fun `a cell asking for its glyph goes ahead of the rest of the stack`() = runBlocking {
        val order = mutableListOf<String>()

        withContext(tracing) {
            traceInTurn(listOf("lights", "garage", "flashlight")) { glyph ->
                order += glyph
                if (glyph == "lights") executor.execute { order += "cell on screen" }
            }
        }

        assertEquals(listOf("lights", "cell on screen", "garage", "flashlight"), order)
    }

    @Test
    fun `a stop ends the pass between two glyphs`() {
        val traced = mutableListOf<String>()
        val inFirst = CountDownLatch(1)
        val stopped = CountDownLatch(1)
        val pass = CoroutineScope(tracing).launch {
            traceInTurn(listOf("lights", "garage", "flashlight")) { glyph ->
                traced += glyph
                inFirst.countDown()
                stopped.await(WAIT_SECONDS, TimeUnit.SECONDS)
            }
        }

        assertTrue(inFirst.await(WAIT_SECONDS, TimeUnit.SECONDS))
        pass.cancel()
        stopped.countDown()
        runBlocking { pass.join() }

        assertTrue(pass.isCancelled)
        assertEquals(listOf("lights"), traced)
    }

    private companion object {
        const val WAIT_SECONDS = 5L
    }
}
