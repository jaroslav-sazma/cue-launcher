package app.cue.launcher.tv.continuewatching

import android.database.Cursor
import android.database.sqlite.SQLiteException
import app.cue.launcher.tv.continuewatching.WatchNextColumns as C
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class WatchNextReaderTest {

    // A provider with TvProvider's strict projection map: an unknown column fails the whole query.
    private class StrictProvider(private val columns: Set<String>) {
        val queries = mutableListOf<List<String>>()

        fun query(projection: Array<String>): Cursor {
            queries += projection.toList()
            projection.firstOrNull { it !in columns }?.let { throw IllegalArgumentException("Invalid column $it") }
            return watchNextCursor(
                mapOf(
                    C.ID to 1L,
                    C.PACKAGE_NAME to "com.netflix.ninja",
                    C.TITLE to "Film",
                    C.SEASON_DISPLAY_NUMBER to "2",
                ),
                columns = projection.toList(),
            )
        }
    }

    @Test
    fun `a provider with every column is asked once, with the full enumerated projection`() {
        val provider = StrictProvider(C.PROJECTION.toSet())
        val reader = WatchNextReader(provider::query)

        val rows = reader.read()

        assertEquals(listOf(C.PROJECTION.toList()), provider.queries)
        assertEquals("2", rows.single().seasonNumber)
    }

    @Test
    fun `a rejected projection is probed column by column once and the missing columns are dropped`() {
        val provider = StrictProvider(C.PROJECTION.toSet() - C.SEASON_DISPLAY_NUMBER - C.POSTER_ART_ASPECT_RATIO)
        val failures = mutableListOf<Exception>()
        val reader = WatchNextReader(provider::query) { failures += it }

        val first = reader.read()
        val probes = provider.queries.size
        val second = reader.read()

        val kept = C.PROJECTION.toList() - C.SEASON_DISPLAY_NUMBER - C.POSTER_ART_ASPECT_RATIO
        assertEquals(1 + C.PROJECTION.size + 1, probes)
        assertEquals(kept, provider.queries.last())
        assertEquals(probes + 1, provider.queries.size)
        assertEquals("Film", first.single().title)
        assertEquals(null, first.single().seasonNumber)
        assertEquals(first, second)
        assertEquals(3, failures.size)
    }

    @Test
    fun `a provider without the key columns yields no rows and is asked in full again next time`() {
        val provider = StrictProvider(C.PROJECTION.toSet() - C.PACKAGE_NAME)
        val reader = WatchNextReader(provider::query)

        assertTrue(reader.read().isEmpty())
        val asked = provider.queries.size
        assertTrue(reader.read().isEmpty())

        assertEquals(C.PROJECTION.toList(), provider.queries[asked])
        assertEquals(2 * asked, provider.queries.size)
    }

    @Test
    fun `a transient database error caches nothing and the next read recovers in full`() {
        val provider = StrictProvider(C.PROJECTION.toSet())
        var failNext = true
        val failures = mutableListOf<Exception>()
        val reader = WatchNextReader(
            query = { projection ->
                if (failNext) {
                    failNext = false
                    throw SQLiteException("database is locked")
                }
                provider.query(projection)
            },
            onColumnFailure = { failures += it },
        )

        assertThrows<SQLiteException> { reader.read() }
        val rows = reader.read()

        assertEquals("2", rows.single().seasonNumber)
        assertEquals(listOf(C.PROJECTION.toList()), provider.queries)
        assertTrue(failures.isEmpty())
    }

    @Test
    fun `a database error while probing caches no subset`() {
        val provider = StrictProvider(C.PROJECTION.toSet() - C.POSTER_ART_ASPECT_RATIO)
        var probes = 0
        val reader = WatchNextReader({ projection ->
            if (projection.size == 1 && ++probes == 3) throw SQLiteException("disk I/O error")
            provider.query(projection)
        })

        assertThrows<SQLiteException> { reader.read() }
        val asked = provider.queries.size
        val rows = reader.read()

        assertEquals(C.PROJECTION.toList(), provider.queries[asked])
        assertEquals("2", rows.single().seasonNumber)
    }

    @Test
    fun `a missing permission is not mistaken for a missing column`() {
        val reader = WatchNextReader({ throw SecurityException("READ_TV_LISTINGS") })

        assertThrows<SecurityException> { reader.read() }
    }

    @Test
    fun `no provider at all reads as no rows`() {
        assertTrue(WatchNextReader({ null }).read().isEmpty())
    }
}
