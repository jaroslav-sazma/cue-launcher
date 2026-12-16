package app.cue.launcher.engine

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FlatMapLatestByTest {

    private val upstream = MutableStateFlow("a" to 1)
    private val started = mutableListOf<String>()

    private val flow = upstream.flatMapLatestBy({ it.first }) { key, values ->
        started += key
        values.map { (name, number) -> "$name$number" }
    }

    @Test
    fun `the latest value under an unchanged key reaches the running transform`() = runTest {
        flow.test {
            assertEquals("a1", awaitItem())

            upstream.value = "a" to 2
            upstream.value = "a" to 3

            awaitUntil("a3")
            assertEquals(listOf("a"), started)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `a new key starts the transform anew`() = runTest {
        flow.test {
            assertEquals("a1", awaitItem())

            upstream.value = "b" to 2
            awaitUntil("b2")
            upstream.value = "a" to 3
            awaitUntil("a3")

            assertEquals(listOf("a", "b", "a"), started)
            cancelAndIgnoreRemainingEvents()
        }
    }

    private suspend fun ReceiveTurbine<String>.awaitUntil(expected: String) {
        do {
            val item = awaitItem()
        } while (item != expected)
    }
}
