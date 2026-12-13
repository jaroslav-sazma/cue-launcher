package app.cue.launcher.system.watch

import app.cue.launcher.data.scenario.DEFAULT_SURFACES
import app.cue.launcher.data.scenario.Scenario
import app.cue.launcher.data.scenario.Surface
import app.cue.launcher.engine.scenario
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WatchRemovalTest {

    private val phone = scenario("phone")
    private val both = scenario("both").copy(surfaces = listOf(Surface.PHONE, Surface.WATCH))
    private val watchOnly = scenario("watch").copy(surfaces = listOf(Surface.WATCH))

    @Test
    fun `the watch's own scenarios are deleted and the shared ones stay on the phone alone`() {
        val plan = watchRemovalPlan(listOf(phone, both, watchOnly))

        assertEquals(listOf("watch"), plan.deleted.map(Scenario::id))
        assertEquals(listOf(both.copy(surfaces = DEFAULT_SURFACES)), plan.phoneOnly)
    }

    @Test
    fun `a phone without watch scenarios has nothing to change`() {
        val plan = watchRemovalPlan(listOf(phone))

        assertTrue(plan.deleted.isEmpty())
        assertTrue(plan.phoneOnly.isEmpty())
    }

    @Test
    fun `the removal changes the scenarios, clears every trace and forgets the watch last`() = runTest {
        val steps = FakeSteps(listOf(phone, both, watchOnly))

        removeWatch(steps)

        assertEquals(
            listOf("scenarios", "delete watch", "update both", "disarm", "forgetPuts", "deleteContent", "forgetSeen"),
            steps.calls,
        )
        assertEquals(listOf("phone", "both"), steps.scenarios.map(Scenario::id))
        assertTrue(steps.scenarios.none(Scenario::showsOnWatch))
    }

    @Test
    fun `the scenarios are read when it runs, not when the dialog showed them`() = runTest {
        val steps = FakeSteps(listOf(phone))

        val plan = removeWatch(steps)

        assertTrue(plan.deleted.isEmpty())
        assertFalse("update" in steps.calls.joinToString())
        assertEquals(listOf("scenarios", "disarm", "forgetPuts", "deleteContent", "forgetSeen"), steps.calls)
    }

    @Test
    fun `a removal that fails halfway keeps the watch seen, and running it again finishes it`() = runTest {
        val steps = FakeSteps(listOf(phone, both, watchOnly), failing = "disarm")

        val failure = runCatching { removeWatch(steps) }.exceptionOrNull()
        assertTrue(failure is IllegalStateException) { "the step's failure reaches the caller: $failure" }
        assertFalse("forgetSeen" in steps.calls)

        steps.failing = null
        steps.calls.clear()
        val plan = removeWatch(steps)

        assertTrue(plan.deleted.isEmpty()) { "the watch's own scenario was deleted the first time" }
        assertTrue(plan.phoneOnly.isEmpty()) { "the shared scenario was converted the first time" }
        assertEquals(listOf("scenarios", "disarm", "forgetPuts", "deleteContent", "forgetSeen"), steps.calls)
        assertEquals(listOf("phone", "both"), steps.scenarios.map(Scenario::id))
        assertTrue(steps.scenarios.none(Scenario::showsOnWatch))
    }

    @Test
    fun `a forgotten watch stays forgotten until it is seen again`() = runTest {
        var stored = true
        val seen = WatchSeenCache(stored = { stored }, store = { stored = true }, clear = { stored = false })
        assertTrue(seen.read())

        seen.forget()
        assertFalse(stored)
        assertTrue(seen.ruledOut)
        seen.heard(true)
        assertTrue(seen.ruledOut) { "a true read before the removal must not bring the watch back" }
        seen.heard(false)
        assertTrue(seen.ruledOut)

        seen.mark()
        assertFalse(seen.ruledOut)
        assertTrue(seen.read())
        assertTrue(stored)
    }

    private class FakeSteps(var scenarios: List<Scenario>, var failing: String? = null) : WatchRemovalSteps {
        val calls = mutableListOf<String>()

        private fun call(name: String) {
            check(name != failing) { "$name failed" }
            calls += name
        }

        override suspend fun scenarios(): List<Scenario> = scenarios.also { call("scenarios") }

        override suspend fun delete(id: String) {
            call("delete $id")
            scenarios = scenarios.filter { it.id != id }
        }

        override suspend fun update(scenarios: List<Scenario>) {
            call("update ${scenarios.joinToString { it.id }}")
            val byId = scenarios.associateBy(Scenario::id)
            this.scenarios = this.scenarios.map { byId[it.id] ?: it }
        }

        override fun disarm() = call("disarm")

        override fun forgetPuts() = call("forgetPuts")

        override suspend fun deleteContent() = call("deleteContent")

        override suspend fun forgetSeen() = call("forgetSeen")
    }
}
