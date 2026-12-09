package app.cue.launcher.tv.helper

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HelperLogTest {

    @Test
    fun `a watch navigation names the video, the profile and the time it was logged`() {
        val line = line(uid = 1_010_123, "Navigated to $TV?launch=menu#/watch?v=dQw4w9WgXcQ&list=x")

        assertEquals(CobaltNavigation(user = 10, wallMillis = 1_796_811_681_219, videoId = "dQw4w9WgXcQ"), parse(line))
    }

    @Test
    fun `any other route, or a watch with a malformed id, leaves the video`() {
        listOf(
            "Navigated to https://www.youtube.com/tv#/search?q=cats",
            "Navigated to https://www.youtube.com/tv#/browse?c=FEtopics",
            "Navigated to https://www.youtube.com/tv?launch=menu",
            "Navigated to https://www.youtube.com/tv#/watch?v=short",
            "Navigated to https://www.youtube.com/tv#/watch?v=dQw4w9WgXc;",
            "Navigated to https://www.youtube.com/tv#/watch?list=x",
            "Navigated to https://www.youtube.com/tv#/watchlater?v=dQw4w9WgXcQ",
        ).forEach { message ->
            assertEquals(CobaltNavigation(0, 1_796_811_681_219, null), parse(line(10_123, message))) { message }
        }
    }

    @Test
    fun `another app's uid, another tag, another level or no navigation is no line of the target's`() {
        listOf(
            line(10_124, "Navigated to https://www.youtube.com/tv#/watch?v=dQw4w9WgXcQ"),
            line(10_123, "Navigated to https://www.youtube.com/tv#/watch?v=dQw4w9WgXcQ", tag = "cobalt2"),
            line(10_123, "Navigated to https://www.youtube.com/tv#/watch?v=dQw4w9WgXcQ", level = "W"),
            line(10_123, "Loaded https://www.youtube.com/tv#/watch?v=dQw4w9WgXcQ"),
            "         1796811681.219 shell 17262 17262 I cobalt  : Navigated to $TV#/watch?v=dQw4w9WgXcQ",
            "--------- beginning of main",
        ).forEach { assertNull(parse(it)) { it } }
    }

    @Test
    fun `a restart goes on from the last line's time, for the target's uids, tag and navigations only`() {
        assertEquals(1_796_811_681_219, logWallMillisOf(line(10_123, "Navigated to x")))
        assertNull(logWallMillisOf("--------- beginning of main"))
        assertEquals(
            listOf(
                "logcat", "-b", "main", "-v", "uid", "-v", "epoch", "-T", "1796811681.009",
                "--uid=10123,1010123", "-s", "cobalt:I", "-e", "Navigated to ",
            ),
            cobaltLogCommand(listOf(10_123, 1_010_123), 1_796_811_681_009),
        )
    }

    @Test
    fun `only a line that may name a navigation leaves the reading thread, Cobalt's prefix or not`() {
        listOf(
            line(10_123, "Navigated to $TV#/watch?v=dQw4w9WgXcQ"),
            line(10_123, "[19734:19763:INFO:shell.cc(688)] Navigated to $TV#/browse"),
            line(10_123, "shell.cc:688] Navigated to $TV?is_account_switch=1#/watch?v=dQw4w9WgXcQ"),
        ).forEach { assertTrue(mayNavigate(it)) { it } }
        listOf(
            line(10_123, "Dispatch DeepLink to application"),
            line(10_123, "Loaded $TV#/watch?v=dQw4w9WgXcQ"),
            "--------- beginning of main",
        ).forEach { assertFalse(mayNavigate(it)) { it } }
    }

    @Test
    fun `a navigation behind Cobalt's own prefix still names its video`() {
        val line = line(10_123, "[19734:19763:INFO:shell.cc(688)] Navigated to $TV?hrld=1#/watch?v=eIC4YbNllxc")

        assertEquals(CobaltNavigation(0, 1_796_811_681_219, "eIC4YbNllxc"), parse(line))
    }

    @Test
    fun `a logcat init adopted from an earlier helper is ours to end, whatever its time and uids`() {
        listOf(
            cobaltLogCommand(listOf(10_123), 1_796_811_681_009),
            cobaltLogCommand(listOf(10_123, 1_010_123), 0),
        ).forEach { argv ->
            assertTrue(isOrphanedCobaltLog(argv, parent = 1, uid = SHELL, ownUid = SHELL)) { argv.toString() }
        }
    }

    @Test
    fun `a logcat with a living parent, another uid or other arguments is left alone`() {
        val ours = cobaltLogCommand(listOf(10_123), 1_796_811_681_009)

        assertFalse(isOrphanedCobaltLog(ours, parent = 4_242, uid = SHELL, ownUid = SHELL))
        assertFalse(isOrphanedCobaltLog(ours, parent = 1, uid = 10_200, ownUid = SHELL))
        listOf(
            listOf("logcat", "-s", "cobalt:I"),
            ours + "-d",
            ours.map { if (it == "cobalt:I") "cobalt:V" else it },
            ours.map { if (it.startsWith("--uid=")) "--uid=10123;reboot" else it },
            ours.map { if (it == "1796811681.009") "now" else it },
            ours.dropLast(2),
            ours.map { if (it == "Navigated to ") "." else it },
            listOf("/system/bin/logcat") + ours.drop(1),
        ).forEach { argv ->
            assertFalse(isOrphanedCobaltLog(argv, parent = 1, uid = SHELL, ownUid = SHELL)) { argv.toString() }
        }
    }

    private fun parse(line: String) = cobaltNavigationOf(line, TARGET_APP_ID)

    private fun line(uid: Int, message: String, tag: String = "cobalt", level: String = "I") =
        "         1796811681.219 $uid 17262 17262 $level $tag  : $message"

    private companion object {
        const val TARGET_APP_ID = 10_123
        const val SHELL = 2_000
        const val TV = "https://www.youtube.com/tv"
    }
}
