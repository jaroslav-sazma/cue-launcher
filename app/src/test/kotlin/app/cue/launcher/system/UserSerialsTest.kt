package app.cue.launcher.system

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class UserSerialsTest {

    private val system = mutableMapOf(OWN to "own", WORK to "work")
    private var lookups = 0
    private var forgetDuringLookup: ((Long) -> Unit)? = null

    private val users = UserSerials(OWN, "own") { serial ->
        lookups++
        system[serial]
    }

    @Test
    fun `the own profile is never looked up`() {
        assertEquals("own", users.get(OWN))
        assertEquals("own", users.known(OWN))
        assertEquals(0, lookups)
    }

    @Test
    fun `a found user is looked up once`() {
        assertNull(users.known(WORK))

        assertEquals("work", users.get(WORK))
        assertEquals("work", users.get(WORK))

        assertEquals("work", users.known(WORK))
        assertEquals(1, lookups)
    }

    @Test
    fun `a miss is asked again, as the profile may yet appear`() {
        assertNull(users.get(LATER))
        system[LATER] = "later"

        assertEquals("later", users.get(LATER))
        assertEquals(2, lookups)
    }

    @Test
    fun `a fresh lookup forgets a removed profile`() {
        users.get(WORK)
        system.remove(WORK)

        assertNull(users.fresh(WORK))

        assertNull(users.known(WORK))
        assertNull(users.get(WORK))
    }

    @Test
    fun `a forgotten profile is looked up again`() {
        users.get(WORK)

        users.forget(WORK)

        assertNull(users.known(WORK))
        assertEquals("work", users.get(WORK))
        assertEquals(2, lookups)
    }

    @Test
    fun `a forget during a lookup wins over what the lookup found`() {
        val racing = UserSerials(OWN, "own") { serial ->
            val found = system[serial]
            system.remove(serial)
            forgetDuringLookup?.invoke(serial)
            found
        }
        forgetDuringLookup = { racing.forget(it) }

        assertEquals("work", racing.get(WORK))

        assertNull(racing.known(WORK))
        assertNull(racing.get(WORK))
    }

    @Test
    fun `forgetting all drops every found user but the own one`() {
        users.get(WORK)
        users.get(LATER)
        system[LATER] = "later"
        users.get(LATER)

        users.forgetAll()

        assertNull(users.known(WORK))
        assertNull(users.known(LATER))
        assertEquals("own", users.known(OWN))
    }

    @Test
    fun `a forget of all during a lookup wins too`() {
        val racing = UserSerials(OWN, "own") { serial ->
            system[serial].also { forgetDuringLookup?.invoke(serial) }
        }
        forgetDuringLookup = { racing.forgetAll() }

        assertEquals("work", racing.fresh(WORK))

        assertNull(racing.known(WORK))
    }

    private companion object {
        const val OWN = 0L
        const val WORK = 10L
        const val LATER = 11L
    }
}
