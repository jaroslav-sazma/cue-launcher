package app.cue.launcher.tv.continuewatching

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

// A Continue title hidden in the launcher (03-IMPLEMENTACE.md §3.1): another app's Watch Next row
// cannot be deleted, so the row leaves it out at read, by its key. Provider ids are stable per
// series, so the key alone would hide a show for good; the last engagement it had when hidden lets
// it come back once it is watched again.
@Entity(tableName = "hidden_continue")
data class HiddenContinueEntity(@PrimaryKey val itemKey: String, val lastEngagementMillis: Long)

@Dao
interface HiddenContinueDao {
    @Query("SELECT * FROM hidden_continue")
    fun observe(): Flow<List<HiddenContinueEntity>>

    @Upsert
    suspend fun hide(hidden: HiddenContinueEntity)

    @Query("DELETE FROM hidden_continue WHERE itemKey IN (:keys)")
    suspend fun delete(keys: List<String>)
}

// Hidden only while Watch Next has not moved its last engagement past the one stored at hiding.
fun ContinueItem.isHiddenBy(hidden: Map<String, Long>): Boolean =
    hidden[key]?.let { lastEngagementMillis <= it } == true

// The records that hide nothing any more: their title left Watch Next or was watched again. An
// empty read prunes nothing, because a failed first read looks the same.
fun staleHidden(items: List<ContinueItem>, hidden: Map<String, Long>): List<String> {
    if (items.isEmpty()) return emptyList()
    val byKey = items.associateBy { it.key }
    return hidden.keys.filter { key -> byKey[key]?.isHiddenBy(hidden) != true }
}

// What the user hid is theirs: a schema change migrates it, never throws it away.
@Database(entities = [HiddenContinueEntity::class], version = 1, exportSchema = true)
abstract class ContinueDatabase : RoomDatabase() {
    abstract fun hidden(): HiddenContinueDao

    companion object {
        const val NAME = "continue.db"
    }
}
