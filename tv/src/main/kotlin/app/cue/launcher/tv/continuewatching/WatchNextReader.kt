package app.cue.launcher.tv.continuewatching

import android.database.Cursor

// Which columns a TV's provider has is only known by asking. The full projection is tried first,
// one query on every TV that has them all. When the provider rejects it — TvProvider's strict
// projection map throws IllegalArgumentException — every column is probed on its own and the subset
// that passes is kept for the life of the reader; a column it lacks then reads as absent. Only that
// exception means a column: anything else (a busy or failing database, a SecurityException) goes to
// the caller and caches nothing, and a subset without the key columns is never kept, so the next
// read tries the full projection again.
internal class WatchNextReader(
    private val query: (projection: Array<String>) -> Cursor?,
    private val onColumnFailure: (Exception) -> Unit = {},
) {

    @Volatile
    private var supported: Array<String>? = null

    fun read(): List<WatchNextRow> {
        val projection = supported ?: WatchNextColumns.PROJECTION
        return try {
            rowsWith(projection)
        } catch (failure: IllegalArgumentException) {
            onColumnFailure(failure)
            supported = null
            readProbed()
        }
    }

    private fun readProbed(): List<WatchNextRow> {
        val probed = WatchNextColumns.PROJECTION.filter(::isSupported).toTypedArray()
        if (!probed.toSet().containsAll(WatchNextColumns.REQUIRED)) return emptyList()
        supported = probed
        return rowsWith(probed)
    }

    private fun isSupported(column: String): Boolean = try {
        query(arrayOf(column))?.close()
        true
    } catch (failure: IllegalArgumentException) {
        onColumnFailure(failure)
        false
    }

    private fun rowsWith(projection: Array<String>): List<WatchNextRow> =
        query(projection)?.use { it.readWatchNextRows() }.orEmpty()
}
