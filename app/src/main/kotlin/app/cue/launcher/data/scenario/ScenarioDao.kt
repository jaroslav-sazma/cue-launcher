package app.cue.launcher.data.scenario

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Suppress("TooManyFunctions")
@Dao
interface ScenarioDao {

    @Query("SELECT * FROM scenario ORDER BY priority DESC, name, id")
    fun observeScenarios(): Flow<List<ScenarioEntity>>

    @Query("SELECT * FROM scenario ORDER BY priority DESC, name, id")
    suspend fun scenarios(): List<ScenarioEntity>

    @Query("SELECT * FROM scenario WHERE id = :id")
    suspend fun scenario(id: String): ScenarioEntity?

    @Query("SELECT id FROM scenario")
    suspend fun ids(): List<String>

    @Query("SELECT COUNT(*) FROM scenario")
    suspend fun count(): Int

    // Never a REPLACE: it deletes the row before inserting it, and the activation's cascade takes the
    // scenario's tile with it. An upsert updates a stored row in place.
    @Upsert
    suspend fun upsertAll(scenarios: List<ScenarioEntity>)

    // A stored scenario keeps its showing tile through any other change, as the tile is drawn from it
    // anew. Switched off, or started by other conditions, the old tile goes: the engine would keep a
    // state's tile that an event's conditions now hold up. Compared with the stored row inside the
    // write's transaction, so an activation the engine writes meanwhile is never deleted by an older
    // comparison, and an autosave after such a change keeps the tile the engine started since.
    @Transaction
    suspend fun save(scenarios: List<Scenario>) {
        val ending = scenarios.filter { saved ->
            scenario(saved.id)?.toScenario()?.let { stored -> endsTile(stored, saved) } == true
        }
        upsertAll(scenarios.map(Scenario::toEntity))
        ending.forEach { deleteActivation(it.id) }
    }

    // A reorder renumbers a whole group at times: written as one, the list never sees half of it,
    // and leaving the screen midway keeps the old order rather than a mix. A row that is gone is
    // skipped. A priority never ends a tile, so this skips save()'s comparison.
    @Transaction
    suspend fun setPriorities(priorities: Map<String, Int>) {
        val changed = priorities.mapNotNull { (id, priority) ->
            scenario(id)?.toScenario()?.copy(priority = priority)?.toEntity()
        }
        if (changed.isNotEmpty()) upsertAll(changed)
    }

    // As an upsert, but a row that is gone is skipped.
    @Update
    suspend fun updateAll(scenarios: List<ScenarioEntity>): Int

    @Query("DELETE FROM scenario_activation WHERE scenarioId = :id")
    suspend fun deleteActivation(id: String): Int

    @Query("DELETE FROM scenario WHERE id = :id")
    suspend fun deleteById(id: String): Int
}

private fun endsTile(stored: Scenario, saved: Scenario): Boolean =
    !saved.enabled || saved.conditions != stored.conditions || saved.match != stored.match
