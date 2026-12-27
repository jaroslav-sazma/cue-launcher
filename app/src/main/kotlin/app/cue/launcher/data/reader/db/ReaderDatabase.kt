package app.cue.launcher.data.reader.db

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase

// Opened by the reader's process only, never by the launcher's: Room assumes one process per file.
// Room has no WITHOUT ROWID, so entry is an ordinary table whose primary key SQLite keeps in an index
// of its own.
const val READER_DATABASE_VERSION = 2

@Database(
    entities = [
        FeedEntity::class,
        EntryEntity::class,
        ArticleEntity::class,
        TabEntity::class,
        IconEntity::class,
        PrefsEntity::class,
        ImageSizeEntity::class,
    ],
    version = READER_DATABASE_VERSION,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
    exportSchema = true,
)
abstract class ReaderDatabase : RoomDatabase() {

    abstract fun readerDao(): ReaderDao
}
