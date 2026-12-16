package app.cue.launcher.tv.apps

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.Locale

class AppLabelsTest {

    private val labels = AppLabels<Pair<String, Long>>()
    private val loads = mutableListOf<Pair<String, Long>>()

    private fun read(keys: List<Pair<String, Long>>, locales: Any = Locale.ENGLISH): List<String> =
        labels.read(locales) { labelOf ->
            keys.map { key -> labelOf(key) { loads += key; "${key.first} v${key.second}" } }
        }

    @Test
    fun `a label is loaded once while its app and the locales stay the same`() {
        val keys = listOf("a" to 1L, "b" to 1L)

        assertEquals(listOf("a v1", "b v1"), read(keys))
        assertEquals(listOf("a v1", "b v1"), read(keys))

        assertEquals(keys, loads)
    }

    @Test
    fun `an updated app loads its label again`() {
        read(listOf("a" to 1L, "b" to 1L))
        loads.clear()

        assertEquals(listOf("a v2", "b v1"), read(listOf("a" to 2L, "b" to 1L)))

        assertEquals(listOf("a" to 2L), loads)
    }

    @Test
    fun `a change of the locales loads every label again`() {
        read(listOf("a" to 1L))
        loads.clear()

        read(listOf("a" to 1L), locales = Locale.forLanguageTag("cs"))

        assertEquals(listOf("a" to 1L), loads)
    }

    @Test
    fun `a label not used by the last read is forgotten`() {
        read(listOf("a" to 1L, "b" to 1L))
        read(listOf("a" to 1L))
        loads.clear()

        read(listOf("a" to 1L, "b" to 1L))

        assertEquals(listOf("b" to 1L), loads)
    }

    @Test
    fun `a read that fails keeps what the last one knew`() {
        read(listOf("a" to 1L))
        loads.clear()

        assertThrows<IllegalStateException> { labels.read(Locale.ENGLISH) { error("the query failed") } }
        read(listOf("a" to 1L))

        assertEquals(emptyList<Pair<String, Long>>(), loads)
    }
}
