package app.cue.launcher.data.scenario

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ScenarioRepositoryTest {

    private val dao = FakeScenarioDao()
    private val repository = ScenarioRepository(dao)

    private fun scenario(
        id: String,
        size: TileSize = TileSize.GRID_1X1,
        priority: Int = 0,
        position: Int? = null,
    ): Scenario = Scenario(
        id = id,
        name = id,
        priority = priority,
        pinnedPosition = position,
        size = size,
        content = TileContent.Template(TemplateLayout.ICON_TEXT),
    )

    private suspend fun pinOf(id: String): Int? = repository.scenario(id)?.pinnedPosition

    @Test
    fun `a position can be shared and saving one pin never removes another`() = runTest {
        repository.save(scenario("silence", priority = 900, position = 2))

        repository.save(scenario("sound", priority = 500, position = 2))

        assertEquals(2, pinOf("silence"))
        assertEquals(2, pinOf("sound"))
        assertEquals(900, repository.scenario("silence")?.priority)
    }

    @Test
    fun `a third scenario can join the same position`() = runTest {
        repository.save(scenario("a", position = 0))
        repository.save(scenario("b", position = 0))
        repository.save(scenario("c", position = 0))

        assertEquals(listOf(0, 0, 0), listOf(pinOf("a"), pinOf("b"), pinOf("c")))
    }

    @Test
    fun `saving a floating scenario leaves every pin alone`() = runTest {
        repository.save(scenario("gate", position = 2))

        repository.save(scenario("sound"))

        assertEquals(2, pinOf("gate"))
    }

    @Test
    fun `unpinning touches only the scenario that was saved`() = runTest {
        repository.save(scenario("silence", position = 2))
        repository.save(scenario("sound", position = 2))

        repository.save(scenario("sound", position = null))

        assertEquals(2, pinOf("silence"))
        assertEquals(null, pinOf("sound"))
    }

    @Test
    fun `import adds scenarios alongside without unpinning anybody`() = runTest {
        repository.save(scenario("gate", position = 2))

        repository.saveAll(listOf(scenario("imported", position = 2)))

        assertEquals(2, pinOf("gate"))
        assertEquals(2, pinOf("imported"))
    }

    @Test
    fun `a save reads nothing beyond the row it writes`() = runTest {
        repository.save(scenario("gate", position = 2))
        repository.save(scenario("sound", position = 2))

        assertEquals(0, dao.fullReads)
    }

    @Test
    fun `an update rewrites stored scenarios in place, keeping their tiles, and adds none`() = runTest {
        val shared = scenario("shared").copy(surfaces = listOf(Surface.PHONE, Surface.WATCH))
        repository.save(shared)
        dao.activations += "shared"
        val phoneOnly = shared.copy(surfaces = DEFAULT_SURFACES)

        val updated = repository.update(listOf(phoneOnly, scenario("deleted meanwhile")))

        assertEquals(1, updated)
        assertEquals(setOf("shared"), dao.activations)
        assertEquals(phoneOnly, repository.scenario("shared"))
        assertEquals(ScenarioFormat.canonicalJson(phoneOnly), dao.scenario("shared")?.json)
        assertEquals(null, repository.scenario("deleted meanwhile"))
    }

    @Test
    fun `a new priority, name, size or content keeps the showing tile`() = runTest {
        repository.save(scenario("gate", priority = 100))
        dao.activations += "gate"

        repository.setPriorities(mapOf("gate" to 900))
        repository.save(scenario("gate", priority = 900, size = TileSize.GRID_2X2).copy(name = "Front gate"))
        repository.save(
            scenario("gate", priority = 900, size = TileSize.GRID_2X2)
                .copy(name = "Front gate", content = TileContent.Template(TemplateLayout.TEXT_ONLY, text = "Open")),
        )
        repository.setEnabled("gate", enabled = true)

        assertEquals(setOf("gate"), dao.activations)
        assertEquals(900, repository.scenario("gate")?.priority)
    }

    @Test
    fun `a renumbered group is written as one, and a scenario that is gone is skipped`() = runTest {
        listOf("a", "b", "c").forEach { repository.save(scenario(it)) }
        val before = dao.writes

        repository.setPriorities(mapOf("a" to 20, "b" to 10, "c" to 0, "deleted meanwhile" to 30))

        assertEquals(1, dao.writes - before)
        assertEquals(listOf(20, 10, 0), listOf("a", "b", "c").map { repository.scenario(it)?.priority })
        assertEquals(null, repository.scenario("deleted meanwhile"))
    }

    @Test
    fun `a renumbering that finds nothing stored writes nothing`() = runTest {
        repository.setPriorities(mapOf("gone" to 10))

        assertEquals(0, dao.writes)
    }

    @Test
    fun `switching a scenario off takes its tile, by the list's switch or by an edit`() = runTest {
        repository.save(scenario("gate"))
        repository.save(scenario("door"))
        dao.activations += setOf("gate", "door")

        repository.setEnabled("gate", enabled = false)
        repository.save(scenario("door").copy(enabled = false))

        assertEquals(emptySet<String>(), dao.activations)
        assertEquals(false, repository.scenario("gate")?.enabled)
    }

    @Test
    fun `other conditions take the tile once, and a save after that keeps the one the engine started`() = runTest {
        val wifi = Condition.Wifi(WifiMode.SSID, ssid = "Home")
        repository.save(scenario("home").copy(conditions = listOf(wifi)))
        dao.activations += "home"

        val gated = scenario("home").copy(conditions = listOf(wifi, Condition.Manual))
        repository.save(gated)
        assertEquals(emptySet<String>(), dao.activations)

        dao.activations += "home"
        repository.save(gated.copy(name = "At home"))
        repository.save(gated.copy(name = "At home", match = ConditionMatch.ALL))
        assertEquals(setOf("home"), dao.activations)

        repository.save(gated.copy(name = "At home", match = ConditionMatch.ANY))
        assertEquals(emptySet<String>(), dao.activations)
    }

    @Test
    fun `saving a new scenario deletes no tile`() = runTest {
        dao.activations += "other"

        repository.save(scenario("new"))
        repository.saveAll(listOf(scenario("imported")))

        assertEquals(setOf("other"), dao.activations)
    }

    @Test
    fun `an import over a stored scenario keeps its tile unless it is off or started otherwise`() = runTest {
        repository.save(scenario("gate"))
        repository.save(scenario("door"))
        repository.save(scenario("lamp"))
        dao.activations += setOf("gate", "door", "lamp")

        repository.saveAll(
            listOf(
                scenario("gate", priority = 900),
                scenario("door").copy(conditions = listOf(Condition.Manual)),
                scenario("lamp").copy(enabled = false),
            ),
        )

        assertEquals(setOf("gate"), dao.activations)
    }
}

// Models the activation's ON DELETE CASCADE, which only deleting the scenario's row fires: an
// upsert and an update rewrite it in place.
private class FakeScenarioDao : ScenarioDao {

    private val rows = MutableStateFlow<Map<String, ScenarioEntity>>(emptyMap())

    val activations = mutableSetOf<String>()

    var fullReads: Int = 0
        private set

    var writes: Int = 0
        private set

    override fun observeScenarios(): Flow<List<ScenarioEntity>> = rows.map { it.values.toList() }

    override suspend fun scenarios(): List<ScenarioEntity> {
        fullReads++
        return rows.value.values.toList()
    }

    override suspend fun scenario(id: String): ScenarioEntity? = rows.value[id]

    override suspend fun ids(): List<String> = rows.value.keys.toList()

    override suspend fun count(): Int = rows.value.size

    override suspend fun upsertAll(scenarios: List<ScenarioEntity>) {
        writes++
        rows.value = rows.value + scenarios.associateBy { it.id }
    }

    override suspend fun deleteActivation(id: String): Int = if (activations.remove(id)) 1 else 0

    override suspend fun updateAll(scenarios: List<ScenarioEntity>): Int {
        val stored = scenarios.filter { it.id in rows.value }
        rows.value = rows.value + stored.associateBy { it.id }
        return stored.size
    }

    override suspend fun deleteById(id: String): Int {
        val existing = rows.value[id] ?: return 0
        activations -= id
        rows.value = rows.value - existing.id
        return 1
    }
}
