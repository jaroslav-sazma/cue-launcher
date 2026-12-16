package app.cue.launcher.tv.continuewatching

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class LeftoverCheckTest {

    private val check = LeftoverCheck()
    private var looks = 0

    private suspend fun look(done: Boolean = true) = check.runIfDue {
        looks++
        done
    }

    @Test
    fun `with the switch off the database is looked at once`() = runTest {
        look()
        look()

        assertEquals(1, looks)
    }

    @Test
    fun `the switch on again brings the next look`() = runTest {
        look()
        check.switchedOn()
        look()
        look()

        assertEquals(2, looks)
    }

    @Test
    fun `a look that found the switch on counts for nothing`() = runTest {
        look(done = false)
        look()

        assertEquals(2, looks)
    }

    @Test
    fun `a look that failed is made again`() = runTest {
        assertThrows<IllegalStateException> { check.runIfDue { error("the database failed") } }
        look()

        assertEquals(1, looks)
    }

    @Test
    fun `a switch-on during a look leaves the next one due`() = runTest {
        check.runIfDue {
            check.switchedOn()
            true
        }
        look()

        assertEquals(1, looks)
    }
}
