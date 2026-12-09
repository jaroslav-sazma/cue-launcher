package app.cue.launcher.tv.continuewatching

import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.DriverManager

class ContinueMigrationTest {

    // A file of version 1 as Room built it, migrated on a real SQLite: Room checks the result against
    // the schema it was built with when it opens it, so it has to be version 2's to the column.
    @Test
    fun `a version 1 file migrated has exactly version 2's tables, and keeps the hidden titles`() {
        sqlite().use { migrated ->
            create(migrated, version = 1)
            migrated.createStatement().use {
                it.execute("INSERT INTO hidden_continue (itemKey, lastEngagementMillis) VALUES ('n/p:1', 50)")
            }

            CONTINUE_MIGRATION_1_2.migrate(supportOf(migrated))

            sqlite().use { fresh ->
                create(fresh, version = 2)
                assertEquals(schemaOf(fresh), schemaOf(migrated))
            }
            assertEquals(listOf("n/p:1" to 50L), hiddenOf(migrated))
        }
    }

    @Test
    fun `the migration builds exactly the table the exported schema has, and keeps the hidden titles' one`() {
        val first = tables(1)
        val second = tables(2)

        assertEquals(setOf("hidden_continue", "youtube_progress"), second.keys)
        assertEquals(first.getValue("hidden_continue"), second.getValue("hidden_continue"))
        assertEquals(
            second.getValue("youtube_progress").replace("\${TABLE_NAME}", "youtube_progress"),
            CREATE_YOUTUBE_PROGRESS,
        )
        assertEquals(1, CONTINUE_MIGRATION_1_2.startVersion)
        assertEquals(2, CONTINUE_MIGRATION_1_2.endVersion)
    }

    private fun sqlite(): Connection = DriverManager.getConnection("jdbc:sqlite::memory:")

    private fun create(connection: Connection, version: Int) {
        val database = database(version)
        val statements = tables(version).map { (name, sql) -> sql.replace("\${TABLE_NAME}", name) } +
            database.getValue("setupQueries").jsonArray.map { it.jsonPrimitive.content }
        connection.createStatement().use { statement -> statements.forEach(statement::execute) }
    }

    // Every table but Room's own, with its columns as SQLite reports them and its indices.
    private fun schemaOf(connection: Connection): Map<String, List<List<String?>>> {
        val tables = connection.createStatement().use { statement ->
            statement.executeQuery(
                "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' " +
                    "AND name != 'room_master_table' ORDER BY name",
            ).use { rows -> generateSequence { if (rows.next()) rows.getString(1) else null }.toList() }
        }
        return tables.associateWith { table ->
            rowsOf(connection, "PRAGMA table_info(`$table`)") + rowsOf(connection, "PRAGMA index_list(`$table`)")
        }
    }

    private fun rowsOf(connection: Connection, query: String): List<List<String?>> =
        connection.createStatement().use { statement ->
            statement.executeQuery(query).use { rows ->
                val columns = rows.metaData.columnCount
                generateSequence { if (rows.next()) (1..columns).map(rows::getString) else null }.toList()
            }
        }

    private fun hiddenOf(connection: Connection): List<Pair<String, Long>> =
        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT itemKey, lastEngagementMillis FROM hidden_continue").use { rows ->
                generateSequence { if (rows.next()) rows.getString(1) to rows.getLong(2) else null }.toList()
            }
        }

    // The migration only runs statements; anything else it asked of the database would fail here.
    private fun supportOf(connection: Connection): SupportSQLiteDatabase = Proxy.newProxyInstance(
        SupportSQLiteDatabase::class.java.classLoader,
        arrayOf(SupportSQLiteDatabase::class.java),
    ) { _, method, args ->
        val sql = args?.singleOrNull() as? String
        check(method.name == "execSQL" && sql != null) { "${method.name} during the migration" }
        connection.createStatement().use { it.execute(sql) }
        null
    } as SupportSQLiteDatabase

    private fun tables(version: Int): Map<String, String> =
        database(version).getValue("entities").jsonArray.associate {
            val entity = it as JsonObject
            entity.getValue("tableName").jsonPrimitive.content to entity.getValue("createSql").jsonPrimitive.content
        }

    private fun database(version: Int): JsonObject =
        Json.parseToJsonElement(File(SCHEMAS, "$version.json").readText()).jsonObject.getValue("database").jsonObject

    private companion object {
        val SCHEMAS = File(XmlText.MODULE_ROOT, "schemas/app.cue.launcher.tv.continuewatching.ContinueDatabase")
    }
}
