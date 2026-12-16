package app.cue.launcher.tv.manage

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PairKeyCacheTest {

    @Test
    fun `the keys are opened once and handed out as copies`() {
        var loads = 0
        val cache = PairKeyCache {
            loads++
            listOf("p1" to ByteArray(4) { 1 })
        }

        val first = cache.copies()
        first.single().second.fill(0)
        val second = cache.copies()

        assertEquals(1, loads)
        assertArrayEquals(ByteArray(4) { 1 }, second.single().second)
        assertNotSame(first.single().second, second.single().second)
    }

    @Test
    fun `a load a removal overtook serves its caller but is not cached`() {
        lateinit var cache: PairKeyCache
        var loads = 0
        val overtaken = ByteArray(4) { 2 }
        cache = PairKeyCache {
            loads++
            if (loads == 1) {
                cache.removed("p2")
                listOf("p1" to ByteArray(4) { 1 }, "p2" to overtaken)
            } else {
                listOf("p1" to ByteArray(4) { 1 })
            }
        }

        val served = cache.copies()
        val next = cache.copies()

        assertEquals(listOf("p1", "p2"), served.map { it.first })
        assertEquals(listOf("p1"), next.map { it.first })
        assertEquals(2, loads)
    }

    @Test
    fun `a load a stop overtook leaves nothing cached`() {
        lateinit var cache: PairKeyCache
        var loads = 0
        cache = PairKeyCache {
            loads++
            if (loads == 1) cache.clear()
            listOf("p1" to ByteArray(4) { 1 })
        }

        cache.copies()
        cache.copies()

        assertEquals(2, loads)
    }

    @Test
    fun `a removal wipes the phone's cached key and a stop wipes the rest`() {
        val one = ByteArray(4) { 1 }
        val two = ByteArray(4) { 2 }
        val cache = PairKeyCache { listOf("p1" to one, "p2" to two) }
        cache.copies()

        cache.removed("p2")
        assertTrue(two.all { it == 0.toByte() })
        assertEquals(listOf("p1"), cache.copies().map { it.first })

        cache.clear()
        assertTrue(one.all { it == 0.toByte() })
    }

    @Test
    fun `a phone paired after the load joins the cached keys`() {
        val cache = PairKeyCache { listOf("p1" to ByteArray(4) { 1 }) }
        cache.copies()

        cache.added("p2", ByteArray(4) { 2 })

        assertEquals(listOf("p1", "p2"), cache.copies().map { it.first })
    }
}
