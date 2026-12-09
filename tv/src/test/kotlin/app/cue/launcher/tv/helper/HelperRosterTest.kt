package app.cue.launcher.tv.helper

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HelperRosterTest {

    @Test
    fun `it runs while the main profile needs it, and ends once it does not`() {
        val roster = HelperRoster(APP_ID)

        assertNull(roster.answered(MAIN, YOUTUBE, TOKEN))
        assertNull(roster.answered(DAUGHTER, NONE, TOKEN))
        assertNull(roster.featuresSet(DAUGHTER, YOUTUBE))
        assertEquals(HelperExit.NoFeatures, roster.featuresSet(MAIN, NONE))
    }

    @Test
    fun `a secondary profile's switches alone do not keep it running`() {
        val roster = HelperRoster(APP_ID)
        roster.answered(MAIN, YOUTUBE, TOKEN)
        roster.answered(DAUGHTER, YOUTUBE, TOKEN)

        assertEquals(HelperExit.NoFeatures, roster.featuresSet(MAIN, NONE))
    }

    @Test
    fun `a main profile with nothing on at its first hello ends it at once`() {
        assertEquals(HelperExit.NoFeatures, HelperRoster(APP_ID).answered(MAIN, NONE, TOKEN))
    }

    @Test
    fun `the launcher's process ending keeps its switches, and its return brings a hello`() {
        val roster = HelperRoster(APP_ID)
        roster.answered(MAIN, YOUTUBE, TOKEN)
        assertNull(roster.helloFor(uid(MAIN, APP_ID)))

        assertTrue(roster.detach(MAIN, TOKEN))
        assertNull(roster.launcherDied(MAIN, userRunning = true, packagePresent = true))

        assertNull(roster.featuresSet(DAUGHTER, NONE), "the main profile's YouTube still keeps it running")
        assertEquals(MAIN, roster.helloFor(uid(MAIN, APP_ID)))
        assertNull(roster.helloFor(uid(MAIN, OTHER_APP)))
    }

    @Test
    fun `a launcher whose token was dead before it could be linked is greeted again`() {
        val roster = HelperRoster(APP_ID)
        roster.answered(MAIN, YOUTUBE, null)

        assertTrue(roster.detach(MAIN, null))
        assertEquals(MAIN, roster.helloFor(uid(MAIN, APP_ID)))
    }

    @Test
    fun `the death of a process the launcher has replaced since detaches nothing`() {
        val roster = HelperRoster(APP_ID)
        roster.answered(MAIN, YOUTUBE, TOKEN)
        roster.answered(MAIN, YOUTUBE, NEWER_TOKEN)

        assertFalse(roster.detach(MAIN, TOKEN))
        assertNull(roster.helloFor(uid(MAIN, APP_ID)))
    }

    @Test
    fun `without the process observer the main profile's launcher ending ends it`() {
        val roster = HelperRoster(APP_ID).apply { followsProcesses = false }
        roster.answered(MAIN, YOUTUBE, TOKEN)
        roster.answered(DAUGHTER, YOUTUBE, TOKEN)

        assertNull(roster.launcherDied(DAUGHTER, userRunning = true, packagePresent = true))
        assertTrue(roster.detach(MAIN, TOKEN))
        assertEquals(HelperExit.OwnerUnfollowed, roster.launcherDied(MAIN, userRunning = true, packagePresent = true))
    }

    @Test
    fun `the launcher uninstalled from the main profile ends it`() {
        val roster = HelperRoster(APP_ID)
        roster.answered(MAIN, YOUTUBE, TOKEN)

        assertEquals(HelperExit.PackageGone, roster.launcherDied(MAIN, userRunning = true, packagePresent = false))
    }

    @Test
    fun `a profile that stopped is forgotten, and greeted again on its next app`() {
        val roster = HelperRoster(APP_ID)
        roster.answered(MAIN, YOUTUBE, TOKEN)
        roster.answered(DAUGHTER, YOUTUBE, TOKEN)
        assertNull(roster.helloFor(uid(DAUGHTER, OTHER_APP)))

        assertNull(roster.launcherDied(DAUGHTER, userRunning = false, packagePresent = true))
        assertEquals(DAUGHTER, roster.helloFor(uid(DAUGHTER, OTHER_APP)))
    }

    @Test
    fun `a profile's first app brings a hello, once`() {
        val roster = HelperRoster(APP_ID)
        roster.answered(MAIN, YOUTUBE, TOKEN)

        assertEquals(DAUGHTER, roster.helloFor(uid(DAUGHTER, OTHER_APP)))
        roster.answered(DAUGHTER, NONE, TOKEN)
        assertNull(roster.helloFor(uid(DAUGHTER, OTHER_APP)))
        assertNull(roster.helloFor(uid(DAUGHTER, APP_ID)))
        assertNull(roster.helloFor(uid(MAIN, OTHER_APP)))
    }

    @Test
    fun `a profile without the launcher is not asked again until the launcher shows up there`() {
        val roster = HelperRoster(APP_ID)
        roster.answered(MAIN, YOUTUBE, TOKEN)

        assertNull(roster.unreachable(DAUGHTER))

        assertNull(roster.helloFor(uid(DAUGHTER, OTHER_APP)))
        assertEquals(DAUGHTER, roster.helloFor(uid(DAUGHTER, APP_ID)))
    }

    @Test
    fun `an owner that cannot be reached at the first hello ends it, later only detaches it`() {
        assertEquals(HelperExit.OwnerUnreachable, HelperRoster(APP_ID).unreachable(MAIN))

        val roster = HelperRoster(APP_ID)
        roster.answered(MAIN, YOUTUBE, TOKEN)
        roster.detach(MAIN, TOKEN)
        roster.launcherDied(MAIN, userRunning = true, packagePresent = true)

        assertNull(roster.unreachable(MAIN))
        assertEquals(MAIN, roster.helloFor(uid(MAIN, APP_ID)))
    }

    @Test
    fun `only the launcher's app id may call, each profile for itself`() {
        fun call(code: Int, uid: Int, vararg ints: Int): HelperCall {
            val queue = ArrayDeque(ints.toList())
            return helperCallOf(code, uid, APP_ID) { queue.removeFirst() }
        }

        assertEquals(HelperCall.Stop, call(HelperProtocol.STOP, uid(MAIN, APP_ID)))
        assertEquals(
            HelperCall.SetFeatures(DAUGHTER, YOUTUBE),
            call(HelperProtocol.SET_FEATURES, uid(DAUGHTER, APP_ID), HelperFeatures.YOUTUBE),
        )
        val refused = listOf(
            call(HelperProtocol.SET_FEATURES, uid(MAIN, OTHER_APP), HelperFeatures.YOUTUBE),
            call(HelperProtocol.STOP, SHELL),
            call(HelperProtocol.STOP, uid(DAUGHTER, APP_ID)),
            call(HelperProtocol.SET_FEATURES, uid(MAIN, APP_ID), 2),
            call(HelperProtocol.SET_FEATURES, uid(MAIN, APP_ID), -1),
        )
        refused.forEach { assertTrue(it is HelperCall.Refused) { "accepted $it" } }
    }

    @Test
    fun `the binder machinery's own codes are not the helper's to answer`() {
        assertTrue(HelperProtocol.ours(HelperProtocol.STOP))
        assertTrue(HelperProtocol.ours(HelperProtocol.SET_FEATURES))
        listOf(0, 1, HelperProtocol.SET_FEATURES + 1, INTERFACE_TRANSACTION).forEach { code ->
            assertFalse(HelperProtocol.ours(code)) { "claimed $code" }
        }
    }

    @Test
    fun `YouTube is the one feature it knows, and the only one that keeps it running`() {
        assertEquals(YOUTUBE, HelperFeatures.validOrNull(1))
        assertNull(HelperFeatures.validOrNull(2))
        assertNull(HelperFeatures.validOrNull(4))
        assertEquals(NONE, HelperFeatures.of(null))
        assertEquals(NONE, HelperFeatures.of(youtube = false))
        assertEquals(YOUTUBE, HelperFeatures.of(youtube = true))
        assertTrue(YOUTUBE.keepRunning)
        assertFalse(NONE.keepRunning)
    }

    private fun uid(user: Int, appId: Int) = user * 100_000 + appId

    private companion object {
        const val APP_ID = 10_123
        const val OTHER_APP = 10_200
        const val SHELL = 2000
        const val MAIN = 0
        const val DAUGHTER = 10
        const val INTERFACE_TRANSACTION = 0x5f4e5446
        val TOKEN = Any()
        val NEWER_TOKEN = Any()
        val NONE = HelperFeatures.NONE
        val YOUTUBE = HelperFeatures(HelperFeatures.YOUTUBE)
    }
}
