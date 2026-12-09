package app.cue.launcher.tv.homeservice

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HomeServiceTest {

    @Test
    fun `the switch is on exactly when the system lists the service, in either form`() {
        assertTrue(enabledIn(FULL, OURS))
        assertTrue(enabledIn("$TALKBACK:$PACKAGE/.homeservice.CueHomeService", OURS.copy(className = SHORT_CLASS)))
        assertTrue(enabledIn("$TALKBACK:$FULL", OURS))

        assertFalse(enabledIn(null, OURS))
        assertFalse(enabledIn("", OURS))
        assertFalse(enabledIn(TALKBACK, OURS))
        assertFalse(enabledIn("app.cue.launcher.tv/$CLASS", OURS))
        assertFalse(enabledIn("$PACKAGE/app.cue.launcher.tv.homeservice.Other", OURS))
        assertFalse(enabledIn("$PACKAGE/", OURS))
    }

    @Test
    fun `an op the system does not know is tried under the next name, and none known is Unknown`() {
        val tried = ArrayList<String>()
        fun modes(known: Map<String, Int>): (String) -> Int = { op ->
            tried += op
            known[op] ?: throw IllegalArgumentException("Unknown operation string: $op")
        }

        assertEquals(AutoStart.Unknown, autoStartOf(modes(emptyMap())))
        assertEquals(AUTO_START_OPS, tried)

        assertEquals(AutoStart.Allowed, autoStartOf(modes(mapOf("AUTO_START" to MODE_ALLOWED))))
        assertEquals(AutoStart.Blocked, autoStartOf(modes(mapOf("android:auto_start" to MODE_IGNORED))))
        assertEquals(AutoStart.Blocked, autoStartOf(modes(mapOf("AUTO_START" to MODE_DEFAULT))))
    }

    @Test
    fun `a vendor's app ops failing in any other way skip that name, and all failing is Unknown`() {
        val refusing: (String) -> Int = { op -> throw SecurityException("No access to $op") }
        val failingFirst: (String) -> Int = { op ->
            if (op == AUTO_START_OPS.first()) throw UnsupportedOperationException("Service died") else MODE_IGNORED
        }

        assertEquals(AutoStart.Unknown, autoStartOf(refusing))
        assertEquals(AutoStart.Blocked, autoStartOf(failingFirst))
    }

    @Test
    fun `the users come from the shell's listing`() {
        val listing = "Users:\n\tUserInfo{0:Owner:c13} running\n\tUserInfo{10:Daughter:410} running\n" +
            "\tUserInfo{11:Guest:414}\n"

        assertEquals(listOf(0, 10, 11), userIdsOf(listing))
        assertEquals(emptyList<Int>(), userIdsOf("Error: no permission"))
    }

    @Test
    fun `AUTO_START is allowed for every user that has the launcher`() {
        val command = autoStartCommand(listOf(0, 10), PACKAGE)

        assertEquals(
            "pm path --user 0 $PACKAGE >/dev/null 2>&1 && " +
                "{ cmd appops set --user 0 $PACKAGE AUTO_START allow >/dev/null 2>&1 || echo CUE_FAIL:0; }; " +
                "pm path --user 10 $PACKAGE >/dev/null 2>&1 && " +
                "{ cmd appops set --user 10 $PACKAGE AUTO_START allow >/dev/null 2>&1 || echo CUE_FAIL:10; }",
            command,
        )
        assertNull(autoStartCommand(emptyList(), PACKAGE))
        assertNull(autoStartCommand(listOf(0), "app.cue; reboot"))
    }

    @Test
    fun `the users the TV refused AUTO_START for come from the command's output`() {
        assertEquals(listOf(0, 10), refusedUsersOf("CUE_FAIL:0\nCUE_FAIL:10\n"))
        assertEquals(emptyList<Int>(), refusedUsersOf(""))
        assertEquals(emptyList<Int>(), refusedUsersOf("uid=2000(shell) gid=2000(shell)\n"))
    }

    @Test
    fun `the service is bound anew by taking it off the list and putting the same list back`() {
        val setting = "$TALKBACK:$FULL"

        assertEquals(
            "settings --user 0 put secure enabled_accessibility_services '$TALKBACK' >/dev/null 2>&1; " +
                "settings --user 0 put secure enabled_accessibility_services '$setting' >/dev/null 2>&1",
            rebindCommand(setting, OURS, user = 0),
        )
        assertEquals(
            "settings --user 0 put secure enabled_accessibility_services '' >/dev/null 2>&1; " +
                "settings --user 0 put secure enabled_accessibility_services '$FULL' >/dev/null 2>&1",
            rebindCommand(FULL, OURS, user = 0),
        )
    }

    @Test
    fun `the shell ignores the hang-up before anything is written, so a cut connection cannot stop it halfway`() {
        val rebind = rebindCommand(FULL, OURS, user = 0)!!

        assertEquals("trap '' HUP PIPE; GRANT; $rebind", allowStartCommand("GRANT", rebind))
        assertEquals("trap '' HUP PIPE; GRANT", allowStartCommand("GRANT"))
    }

    @Test
    fun `nothing is rebound that is not enabled or could not be quoted as it is`() {
        assertNull(rebindCommand(null, OURS, user = 0))
        assertNull(rebindCommand(TALKBACK, OURS, user = 0))
        assertNull(rebindCommand("$FULL:evil/'x", OURS, user = 0))
        assertNull(rebindCommand("$FULL:a b/c", OURS, user = 0))
    }

    private companion object {
        const val PACKAGE = "app.cue.launcher.tv.debug"
        const val CLASS = "app.cue.launcher.tv.homeservice.CueHomeService"
        const val SHORT_CLASS = "$PACKAGE.homeservice.CueHomeService"
        const val FULL = "$PACKAGE/$CLASS"
        const val TALKBACK = "com.google.android.marvin.talkback/com.google.android.marvin.talkback.TalkBackService"
        const val MODE_ALLOWED = 0
        const val MODE_IGNORED = 1
        const val MODE_DEFAULT = 3
        val OURS = ServiceName(PACKAGE, CLASS)
    }
}
