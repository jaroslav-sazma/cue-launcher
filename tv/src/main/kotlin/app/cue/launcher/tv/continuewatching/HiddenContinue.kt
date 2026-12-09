package app.cue.launcher.tv.continuewatching

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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

// The records that hide nothing any more: their title left its source or was watched again. Only a
// source that was read prunes its own records, and an empty read of it prunes nothing, because a
// failed first read looks the same.
fun staleHidden(
    items: List<ContinueItem>,
    hidden: Map<String, Long>,
    read: Set<ContinueOrigin> = ContinueOrigin.entries.toSet(),
): List<String> {
    val byKey = items.associateBy { it.key }
    val pruned = read.filterTo(HashSet()) { origin -> items.any { ContinueOrigin.of(it.key) == origin } }
    return hidden.keys.filter { key -> ContinueOrigin.of(key) in pruned && byKey[key]?.isHiddenBy(hidden) != true }
}

// What the user hid is theirs: a schema change migrates it, never throws it away.
@Database(
    entities = [HiddenContinueEntity::class, YoutubeProgressEntity::class],
    version = 2,
    exportSchema = true,
)
abstract class ContinueDatabase : RoomDatabase() {
    abstract fun hidden(): HiddenContinueDao

    abstract fun youtube(): YoutubeProgressDao

    companion object {
        const val NAME = "continue.db"
    }
}

// Version 2 adds YouTube's history beside the hidden titles, which stay as they are. The statement is
// the one the exported schema names (ContinueMigrationTest), so Room's check at opening holds.
internal val CONTINUE_MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(CREATE_YOUTUBE_PROGRESS)
    }
}

internal const val CREATE_YOUTUBE_PROGRESS = "CREATE TABLE IF NOT EXISTS `youtube_progress` " +
    "(`videoId` TEXT NOT NULL, `title` TEXT NOT NULL, `channel` TEXT, `positionMs` INTEGER NOT NULL, " +
    "`durationMs` INTEGER NOT NULL, `lastWatchedMillis` INTEGER NOT NULL, PRIMARY KEY(`videoId`))"
