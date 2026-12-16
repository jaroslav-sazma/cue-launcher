package app.cue.launcher.tv.homeservice

import android.app.ActivityManager.RunningAppProcessInfo
import android.app.ApplicationExitInfo
import android.view.KeyEvent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.lang.reflect.Modifier

// The home service's state machine over the window sequences seen on the TCL.
class HomeGuardTest {

    @Test
    fun `Home is swallowed down, held and up, and its release opens the launcher as a press`() {
        val guard = consented()

        assertEquals(KeyVerdict.Swallow, guard.key(KeyEvent.KEYCODE_HOME, KeyEvent.ACTION_DOWN))
        assertEquals(KeyVerdict.SwallowHome, guard.key(KeyEvent.KEYCODE_HOME, KeyEvent.ACTION_UP))
    }

    @Test
    fun `a start whose extras cannot be unparcelled reads as one without extras`() {
        val extras = mapOf(PRESSED_AT_EXTRA to 5L, RESCUE_EXTRA to true)
        val read = homeStartExtrasOf(
            long = { name, default -> extras[name] as? Long ?: default },
            flag = { name, default -> extras[name] as? Boolean ?: default },
        )
        val corrupt = homeStartExtrasOf(
            long = { _, _ -> throw IllegalStateException("malformed parcel") },
            flag = { _, default -> default },
        )

        assertEquals(HomeStartExtras(pressedAt = 5, rescue = true), read)
        assertEquals(HomeStartExtras(), corrupt)
    }

    @Test
    fun `2x Home is two presses, each opening the launcher`() {
        val guard = consented()
        guard.window(NETFLIX, NETFLIX_ACTIVITY)

        assertEquals(listOf(HomeAction.Home, HomeAction.Home), List(2) { guard.press(KeyEvent.KEYCODE_HOME) })
    }

    @Test
    fun `a long press of Home is one press too, its repeats swallowed`() {
        val guard = consented()

        val held = listOf(
            guard.key(KeyEvent.KEYCODE_HOME, KeyEvent.ACTION_DOWN),
            guard.key(KeyEvent.KEYCODE_HOME, KeyEvent.ACTION_DOWN, repeat = 1),
            guard.key(KeyEvent.KEYCODE_HOME, KeyEvent.ACTION_DOWN, repeat = 20),
            guard.key(KeyEvent.KEYCODE_HOME, KeyEvent.ACTION_UP),
        )

        assertEquals(List(3) { KeyVerdict.Swallow } + KeyVerdict.SwallowHome, held)
    }

    @Test
    fun `a Home press goes as its way down went, whatever the consent does before its release`() {
        val given = HomeGuard(CUE)
        assertEquals(KeyVerdict.Pass, given.key(KeyEvent.KEYCODE_HOME, KeyEvent.ACTION_DOWN))
        given.consent = true
        assertEquals(KeyVerdict.Pass, given.key(KeyEvent.KEYCODE_HOME, KeyEvent.ACTION_DOWN, repeat = 1))
        assertEquals(KeyVerdict.Pass, given.key(KeyEvent.KEYCODE_HOME, KeyEvent.ACTION_UP), "the system's own press")

        val withdrawn = consented()
        assertEquals(KeyVerdict.Swallow, withdrawn.key(KeyEvent.KEYCODE_HOME, KeyEvent.ACTION_DOWN))
        withdrawn.consent = false
        assertEquals(KeyVerdict.Swallow, withdrawn.key(KeyEvent.KEYCODE_HOME, KeyEvent.ACTION_DOWN, repeat = 1))
        assertEquals(KeyVerdict.SwallowHome, withdrawn.key(KeyEvent.KEYCODE_HOME, KeyEvent.ACTION_UP), "no lone UP")
        assertEquals(KeyVerdict.Pass, withdrawn.key(KeyEvent.KEYCODE_HOME, KeyEvent.ACTION_DOWN))
    }

    @Test
    fun `a Home release without its way down passes`() {
        val guard = consented()

        assertEquals(KeyVerdict.Pass, guard.key(KeyEvent.KEYCODE_HOME, KeyEvent.ACTION_UP))
        assertEquals(HomeAction.Home, guard.press(KeyEvent.KEYCODE_HOME))
    }

    @Test
    fun `any other key passes at once`() {
        val guard = consented()
        guard.assistantResults()

        listOf(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE).forEach {
            assertEquals(KeyVerdict.Pass, guard.key(it, KeyEvent.ACTION_DOWN))
            assertEquals(KeyVerdict.Pass, guard.key(it, KeyEvent.ACTION_UP))
        }
    }

    @Test
    fun `Assistant, its results, Back - the launcher opens instead of Google TV's home`() {
        val guard = consented()

        assertEquals(HomeAction.None, guard.window(ASSISTANT, ASSISTANT_PANEL))
        assertEquals(HomeAction.None, guard.window(GoogleTv.PACKAGE, GoogleTv.GATEWAY))
        assertEquals(HomeMode.Assistant, guard.mode)
        assertEquals(HomeAction.None, guard.window(GoogleTv.PACKAGE, GoogleTv.HOME))

        assertEquals(KeyVerdict.SwallowRescue, guard.key(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_DOWN))
        assertEquals(KeyVerdict.Swallow, guard.key(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_DOWN, repeat = 1))
        assertEquals(KeyVerdict.Swallow, guard.key(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_UP))
        assertEquals(HomeMode.Normal, guard.mode)
        assertEquals(HomeAction.None, guard.window(CUE, CUE_ACTIVITY))
        assertEquals(KeyVerdict.Pass, guard.key(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_DOWN))
    }

    @Test
    fun `Back on a title's detail goes back to the results, and the next Back opens the launcher`() {
        val guard = consented()
        guard.assistantResults()

        assertEquals(HomeAction.None, guard.window(GoogleTv.PACKAGE, GoogleTv.TITLE))
        assertEquals(HomeAction.None, guard.press(KeyEvent.KEYCODE_BACK))
        assertEquals(HomeAction.None, guard.window(GoogleTv.PACKAGE, GoogleTv.HOME))
        assertEquals(HomeAction.Rescue, guard.press(KeyEvent.KEYCODE_BACK))
    }

    @Test
    fun `an app opened from the results gets its Back, and the results it returns to stay`() {
        val guard = consented()
        guard.assistantResults()

        assertEquals(HomeAction.None, guard.window(NETFLIX, NETFLIX_ACTIVITY))
        assertEquals(KeyVerdict.Pass, guard.key(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_DOWN))
        assertEquals(KeyVerdict.Pass, guard.key(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_UP))
        assertEquals(HomeAction.None, guard.window(GoogleTv.PACKAGE, GoogleTv.HOME))
        assertEquals(HomeMode.Assistant, guard.mode)
    }

    @Test
    fun `standby ends the Assistant's mode, so Google TV's home on waking is replaced`() {
        val guard = consented()
        guard.assistantResults()
        guard.window(NETFLIX, NETFLIX_ACTIVITY)

        guard.onScreenOff()

        assertEquals(HomeMode.Normal, guard.mode)
        assertEquals(HomeAction.Rescue, guard.window(GoogleTv.PACKAGE, GoogleTv.HOME))
    }

    @Test
    fun `Home finds the launcher in front, or under a screensaver started over it, and nothing else`() {
        val guard = consented()
        assertFalse(guard.inCue, "nothing told yet")

        guard.window(CUE, CUE_ACTIVITY)
        assertTrue(guard.inCue)
        assertEquals(HomeAction.None, guard.window(DREAM, DREAM_ACTIVITY))
        assertEquals(Front.Dream, guard.front)
        assertTrue(guard.inCue, "the screensaver over the launcher")
        assertEquals(HomeAction.Dismiss, guard.press(KeyEvent.KEYCODE_HOME))
        assertTrue(guard.inCue)
        assertTrue(guard.wake(), "still in front once the key is answered")
        assertEquals(Front.Cue, guard.front, "the screensaver ended with the press")
        assertTrue(guard.inCue)

        guard.window(NETFLIX, NETFLIX_ACTIVITY)
        assertFalse(guard.inCue)
        guard.window(DREAM, DREAM_ACTIVITY)
        assertFalse(guard.inCue, "the screensaver over another app")
        guard.window(GoogleTv.PACKAGE, GoogleTv.HOME)
        assertFalse(guard.inCue)
    }

    // Nothing tells what such a screensaver stands over, so the launcher reads its Home as a return
    // from another app and starts its rows afresh; the launcher's window after it is in front again.
    @Test
    fun `a screensaver on before the service connects stands over nothing known, so its Home is not in Cue`() {
        val guard = consented()
        guard.onConnected(previousBoot = null, currentBoot = 1, restarted = false)

        assertEquals(HomeAction.None, guard.window(DREAM, DREAM_ACTIVITY))
        assertEquals(Front.Dream, guard.front)
        assertFalse(guard.inCue)
        assertEquals(HomeAction.Wake, guard.press(KeyEvent.KEYCODE_HOME))
        assertTrue(guard.wake())
        assertFalse(guard.inCue)

        guard.window(CUE, CUE_ACTIVITY)
        assertTrue(guard.inCue)
    }

    // Google TV's own screensaver, as the emulator runs it: its windows are panes, and only the system's
    // broadcasts tell it is there. Over the launcher Home only ends it; over another app it ends it
    // and then opens the launcher.
    @Test
    fun `Home over a screensaver the system reports ends it first, and only ends it when Cue was under it`() {
        val overCue = consented()
        overCue.window(CUE, CUE_ACTIVITY)
        overCue.dreaming = true
        overCue.window(DREAM, PANE)
        assertTrue(overCue.inCue)
        assertEquals(KeyVerdict.Swallow, overCue.key(KeyEvent.KEYCODE_HOME, KeyEvent.ACTION_DOWN))
        assertEquals(KeyVerdict.SwallowDismiss, overCue.key(KeyEvent.KEYCODE_HOME, KeyEvent.ACTION_UP))
        assertTrue(overCue.inCue)
        assertTrue(overCue.wake())
        assertFalse(overCue.dreaming)
        assertEquals(HomeAction.Home, overCue.press(KeyEvent.KEYCODE_HOME), "ended with the first press")
        assertFalse(overCue.wake(), "a plain press has nothing to end")

        val overApp = consented()
        overApp.window(NETFLIX, NETFLIX_ACTIVITY)
        overApp.dreaming = true
        overApp.window(DREAM, PANE)
        assertEquals(HomeAction.Wake, overApp.press(KeyEvent.KEYCODE_HOME))
        assertTrue(overApp.wake())
        assertFalse(overApp.inCue)
    }

    // The screensaver had ended when Home came, but the system's broadcast was still on its way: the
    // Back would reach the launcher or the app it stood over.
    @Test
    fun `a screensaver that ends between the key and its answer takes no Back`() {
        val reported = consented()
        reported.window(NETFLIX, NETFLIX_ACTIVITY)
        reported.dreaming = true
        assertEquals(HomeAction.Wake, reported.press(KeyEvent.KEYCODE_HOME))
        reported.dreaming = false
        assertFalse(reported.wake())
        assertEquals(Front.App, reported.front)

        val shown = consented()
        shown.window(CUE, CUE_ACTIVITY)
        shown.window(DREAM, DREAM_ACTIVITY)
        assertEquals(HomeAction.Dismiss, shown.press(KeyEvent.KEYCODE_HOME))
        shown.window(CUE, CUE_ACTIVITY)
        assertFalse(shown.wake())
        assertTrue(shown.inCue)
    }

    @Test
    fun `two Home presses over one screensaver end it with one Back`() {
        val guard = consented()
        guard.window(CUE, CUE_ACTIVITY)
        guard.dreaming = true
        assertEquals(HomeAction.Dismiss, guard.press(KeyEvent.KEYCODE_HOME))
        assertEquals(HomeAction.Dismiss, guard.press(KeyEvent.KEYCODE_HOME))

        assertTrue(guard.wake())
        assertFalse(guard.wake())
        assertEquals(HomeAction.Home, guard.press(KeyEvent.KEYCODE_HOME), "its broadcast not come yet")
    }

    @Test
    fun `the screen going off ends a screensaver and a wake still waiting`() {
        val guard = consented()
        guard.window(CUE, CUE_ACTIVITY)
        guard.window(DREAM, DREAM_ACTIVITY)
        guard.dreaming = true
        assertEquals(HomeAction.Dismiss, guard.press(KeyEvent.KEYCODE_HOME))

        guard.onScreenOff()

        assertFalse(guard.dreaming)
        assertEquals(Front.Cue, guard.front)
        assertFalse(guard.wake())
        assertEquals(HomeAction.Home, guard.press(KeyEvent.KEYCODE_HOME))
    }

    @Test
    fun `a screensaver that ended on its own leaves Home a plain press`() {
        val guard = consented()
        guard.window(CUE, CUE_ACTIVITY)
        guard.dreaming = true
        guard.dreaming = false
        assertEquals(HomeAction.Home, guard.press(KeyEvent.KEYCODE_HOME))

        guard.window(DREAM, DREAM_ACTIVITY)
        guard.dreaming = false
        assertEquals(Front.Cue, guard.front, "what it stood over, without a window saying so")
        assertEquals(HomeAction.Home, guard.press(KeyEvent.KEYCODE_HOME))
    }

    @Test
    fun `without the consent Home over a screensaver passes to the system, which ends it`() {
        val guard = HomeGuard(CUE)
        guard.window(CUE, CUE_ACTIVITY)
        guard.dreaming = true

        assertEquals(KeyVerdict.Pass, guard.key(KeyEvent.KEYCODE_HOME, KeyEvent.ACTION_DOWN))
        assertEquals(KeyVerdict.Pass, guard.key(KeyEvent.KEYCODE_HOME, KeyEvent.ACTION_UP))
    }

    // As the emulator's Google TV shows its ambient mode: panes only, never the activity.
    @Test
    fun `Google TV's ambient mode leaves in front what it stands over`() {
        val guard = consented()

        guard.window(CUE, CUE_ACTIVITY)
        guard.window(DREAM, PANE)
        assertTrue(guard.inCue)

        guard.window(SETTINGS, "$SETTINGS.MainSettings")
        guard.window(DREAM, PANE)
        guard.window(SETTINGS, PANE)
        assertFalse(guard.inCue)
    }

    @Test
    fun `the Assistant's mode ends half an hour after its last results, not while they come again`() {
        val guard = consented()
        guard.assistantResults(at = 0L)
        guard.window(NETFLIX, NETFLIX_ACTIVITY, at = 20 * MINUTE)
        assertEquals(HomeAction.None, guard.window(GoogleTv.PACKAGE, GoogleTv.HOME, at = 29 * MINUTE))
        guard.window(NETFLIX, NETFLIX_ACTIVITY, at = 50 * MINUTE)
        assertEquals(HomeAction.None, guard.window(GoogleTv.PACKAGE, GoogleTv.HOME, at = 58 * MINUTE), "29 min ago")

        guard.window(NETFLIX, NETFLIX_ACTIVITY, at = 60 * MINUTE)
        assertEquals(HomeAction.Rescue, guard.window(GoogleTv.PACKAGE, GoogleTv.HOME, at = 88 * MINUTE))
        assertEquals(HomeMode.Normal, guard.mode)
    }

    @Test
    fun `the gateway again starts the Assistant's half hour again`() {
        val guard = consented()
        guard.assistantResults(at = 0L)

        guard.assistantResults(at = 40 * MINUTE)

        assertEquals(HomeMode.Assistant, guard.mode)
        assertEquals(HomeAction.None, guard.window(GoogleTv.PACKAGE, GoogleTv.HOME, at = 60 * MINUTE))
        assertEquals(HomeAction.Rescue, guard.press(KeyEvent.KEYCODE_BACK))
    }

    @Test
    fun `Home on the results opens the launcher and ends the Assistant's mode`() {
        val guard = consented()
        guard.assistantResults()

        assertEquals(HomeAction.Home, guard.press(KeyEvent.KEYCODE_HOME))
        assertEquals(HomeMode.Normal, guard.mode)
        assertEquals(HomeAction.Rescue, guard.window(GoogleTv.PACKAGE, GoogleTv.HOME))
    }

    @Test
    fun `Google TV's home in front outside the results is replaced - standby, Back from its app, a foreign HOME`() {
        val guard = consented()

        assertEquals(HomeAction.Rescue, guard.window(GoogleTv.PACKAGE, GoogleTv.HOME))
        guard.window(CUE, CUE_ACTIVITY)
        guard.window(NETFLIX, NETFLIX_ACTIVITY)
        assertEquals(HomeAction.Rescue, guard.window(GoogleTv.PACKAGE, GoogleTv.HOME))
        assertEquals(KeyVerdict.Pass, guard.key(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_DOWN))
    }

    @Test
    fun `the launcher in front ends the Assistant's mode, entered under the alias's name too`() {
        val guard = consented()
        guard.window(GoogleTv.PACKAGE, GoogleTv.DEEP_LINK)
        assertEquals(HomeMode.Assistant, guard.mode)

        guard.window(CUE, CUE_ACTIVITY)

        assertEquals(HomeMode.Normal, guard.mode)
        assertEquals(HomeAction.Rescue, guard.window(GoogleTv.PACKAGE, GoogleTv.HOME))
    }

    @Test
    fun `the system's panels over the results do not take them out of front`() {
        val guard = consented()
        guard.assistantResults()

        guard.window(SYSTEM_UI, "$SYSTEM_UI.volume.VolumeDialog")

        assertEquals(Front.GoogleTvHome, guard.front)
        assertEquals(HomeAction.Rescue, guard.press(KeyEvent.KEYCODE_BACK))
    }

    @Test
    fun `panes inside a window and a window going away late are not what is in front`() {
        val guard = consented()
        guard.assistantResults()

        guard.window(GoogleTv.PACKAGE, "android.widget.FrameLayout")
        guard.window(SETTINGS, "android.widget.FrameLayout")
        guard.window(CUE, "android.view.View")
        guard.window(NETFLIX, null)

        assertEquals(Front.GoogleTvHome, guard.front)
        assertEquals(HomeMode.Assistant, guard.mode)
        assertEquals(HomeAction.Rescue, guard.press(KeyEvent.KEYCODE_BACK))
    }

    @Test
    fun `a Google TV that names its activities otherwise leaves only Home`() {
        val guard = consented()

        assertEquals(HomeAction.None, guard.window(GoogleTv.PACKAGE, "${GoogleTv.PACKAGE}.v2.Gateway"))
        assertEquals(HomeMode.Normal, guard.mode)
        assertEquals(HomeAction.None, guard.window(GoogleTv.PACKAGE, "${GoogleTv.PACKAGE}.v2.Home"))
        assertEquals(HomeAction.None, guard.press(KeyEvent.KEYCODE_BACK))
        assertEquals(HomeAction.Home, guard.press(KeyEvent.KEYCODE_HOME))
    }

    @Test
    fun `without the consent every key passes and nothing opens`() {
        val guard = HomeGuard(CUE)
        guard.assistantResults()

        listOf(KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_BACK).forEach { code ->
            listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP).forEach { action ->
                assertEquals(KeyVerdict.Pass, guard.key(code, action))
            }
        }
        guard.window(CUE, CUE_ACTIVITY)
        assertEquals(HomeAction.None, guard.window(GoogleTv.PACKAGE, GoogleTv.HOME))

        guard.consent = true
        assertEquals(HomeAction.Home, guard.press(KeyEvent.KEYCODE_HOME))
    }

    @Test
    fun `a Back whose release never came does not swallow the next press`() {
        val guard = consented()
        guard.assistantResults()
        guard.key(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_DOWN)
        guard.window(NETFLIX, NETFLIX_ACTIVITY)

        assertEquals(KeyVerdict.Pass, guard.key(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_DOWN))
    }

    @Test
    fun `once connected the launcher opens only in the boot after one it ran in, over Google TV's home`() {
        val overGoogleTv = consented().apply { window(GoogleTv.PACKAGE, GoogleTv.HOME) }
        assertEquals(HomeAction.Rescue, overGoogleTv.onConnected(4, 5, restarted = false))
        val overItsOther = consented().apply { window(GoogleTv.PACKAGE, "${GoogleTv.PACKAGE}.v2.Home") }
        assertEquals(HomeAction.Rescue, overItsOther.onConnected(4, 5, restarted = false))

        val atHome = { consented().apply { window(GoogleTv.PACKAGE, GoogleTv.HOME) } }
        assertEquals(HomeAction.None, atHome().onConnected(5, 5, restarted = false), "an update, enabled in this boot")
        assertEquals(HomeAction.None, atHome().onConnected(null, 5, restarted = false), "no consent, or the first one")
        assertEquals(HomeAction.None, atHome().onConnected(3, 5, restarted = false), "enabled again in the settings")
        assertEquals(HomeAction.None, atHome().onConnected(6, 5, restarted = false), "a reset count")
        assertEquals(HomeAction.None, atHome().onConnected(4, null, restarted = false), "a TV without a boot count")
        val overApp = consented().apply { window(SETTINGS, "$SETTINGS.MainSettings") }
        assertEquals(HomeAction.None, overApp.onConnected(4, 5, restarted = false))
        val overCue = consented().apply { window(CUE, CUE_ACTIVITY) }
        assertEquals(HomeAction.None, overCue.onConnected(4, 5, restarted = false))
        val overResults = consented().apply { assistantResults() }
        assertEquals(HomeAction.None, overResults.onConnected(4, 5, restarted = false))
        assertEquals(HomeAction.None, overResults.onStartWait())
    }

    @Test
    fun `the launcher's restart from the front opens it again, in the same boot it ran in`() {
        val atHome = { consented().apply { window(GoogleTv.PACKAGE, GoogleTv.HOME) } }

        assertEquals(HomeAction.Rescue, atHome().onConnected(5, 5, restarted = true))
        assertEquals(HomeAction.None, atHome().onConnected(null, 5, restarted = true), "no consent")
        assertEquals(HomeAction.None, atHome().onConnected(3, 5, restarted = true), "not running before")
        val overApp = consented().apply { window(NETFLIX, NETFLIX_ACTIVITY) }
        assertEquals(HomeAction.None, overApp.onConnected(5, 5, restarted = true))
    }

    @Test
    fun `a front unknown at the start is told by the first window, the launcher opening over Google TV only`() {
        val toGoogleTv = consented()
        assertEquals(HomeAction.None, toGoogleTv.onConnected(4, 5, restarted = false))
        assertEquals(HomeAction.None, toGoogleTv.window(ASSISTANT, ASSISTANT_PANEL))
        assertEquals(HomeAction.Rescue, toGoogleTv.window(GoogleTv.PACKAGE, "${GoogleTv.PACKAGE}.v2.Home"))
        assertEquals(HomeAction.None, toGoogleTv.onStartWait(), "decided once")

        val toInput = consented()
        toInput.onConnected(4, 5, restarted = false)
        assertEquals(HomeAction.None, toInput.window(TV_INPUT, TV_INPUT_ACTIVITY))
        assertEquals(HomeAction.None, toInput.onStartWait())
        assertEquals(HomeAction.None, toInput.window(NETFLIX, NETFLIX_ACTIVITY))

        val toResults = consented()
        toResults.onConnected(5, 5, restarted = true)
        toResults.assistantResults()
        assertEquals(HomeAction.None, toResults.onStartWait())
    }

    @Test
    fun `a front unknown that no window tells within the wait was Google TV's, shown before the connection`() {
        val guard = consented()

        assertEquals(HomeAction.None, guard.onConnected(4, 5, restarted = false))

        assertEquals(HomeAction.Rescue, guard.onStartWait())
        assertEquals(HomeAction.None, guard.onStartWait())
        assertEquals(HomeAction.None, consented().onStartWait(), "no start")
    }

    @Test
    fun `the launcher restarted from the front moments ago in this boot, after an update, a crash or an ANR`() {
        listOf(
            ApplicationExitInfo.REASON_PACKAGE_UPDATED,
            ApplicationExitInfo.REASON_CRASH,
            ApplicationExitInfo.REASON_CRASH_NATIVE,
            ApplicationExitInfo.REASON_ANR,
        ).forEach { reason ->
            assertTrue(restartedInFront(listOf(exit(reason, at = NOW_WALL - 5_000L)), NOW_WALL, BOOTED_WALL)) {
                "reason $reason"
            }
        }
    }

    @Test
    fun `no restart from the front - the user's stop, behind another app, long ago, another boot, a crash loop`() {
        val notRestarted = mapOf(
            "the user's stop" to listOf(exit(ApplicationExitInfo.REASON_USER_REQUESTED)),
            "killed for memory" to listOf(exit(ApplicationExitInfo.REASON_LOW_MEMORY)),
            "behind another app, the service bound" to
                listOf(exit(ApplicationExitInfo.REASON_PACKAGE_UPDATED, importance = FOREGROUND_SERVICE)),
            "long ago" to listOf(exit(ApplicationExitInfo.REASON_CRASH, at = NOW_WALL - 31_000L)),
            "never" to emptyList(),
            "a crash loop" to listOf(
                exit(ApplicationExitInfo.REASON_CRASH),
                exit(ApplicationExitInfo.REASON_ANR, at = NOW_WALL - 40_000L),
            ),
        )

        notRestarted.forEach { (case, exits) -> assertFalse(restartedInFront(exits, NOW_WALL, BOOTED_WALL), case) }
        val bootedMomentsAgo = NOW_WALL - 3_000L
        val beforeBoot = listOf(exit(ApplicationExitInfo.REASON_CRASH, at = NOW_WALL - 5_000L))
        assertFalse(restartedInFront(beforeBoot, NOW_WALL, bootedMomentsAgo), "a quick boot after the exit")
        val afterUpdate = listOf(
            exit(ApplicationExitInfo.REASON_CRASH),
            exit(ApplicationExitInfo.REASON_PACKAGE_UPDATED, at = NOW_WALL - 20_000L),
        )
        assertTrue(restartedInFront(afterUpdate, NOW_WALL, BOOTED_WALL), "one crash after an update")
    }

    // Every key of the TV waits for onKey, so the guard holds nothing that could do I/O or block —
    // only its own flags — and a key costs no measurable time.
    @Test
    fun `the key path holds only plain state and costs nothing`() {
        val allowed = setOf(
            Boolean::class.javaPrimitiveType,
            Long::class.javaPrimitiveType,
            String::class.java,
            HomeMode::class.java,
            Front::class.java,
        )
        val fields = HomeGuard::class.java.declaredFields.filterNot { Modifier.isStatic(it.modifiers) }
        fields.forEach { assertTrue(it.type in allowed) { "${it.name}: ${it.type}" } }
        assertEquals(listOf(String::class.java), HomeGuard::class.java.constructors.single().parameterTypes.toList())

        val guard = consented()
        val started = System.nanoTime()
        repeat(KEYS) { guard.key(KeyEvent.KEYCODE_DPAD_DOWN, it % 2) }
        val elapsedMillis = (System.nanoTime() - started) / NANOS_PER_MILLI
        assertTrue(elapsedMillis < KEYS_BUDGET_MILLIS) { "$KEYS keys took $elapsedMillis ms" }
    }

    private fun consented() = HomeGuard(CUE).apply { consent = true }

    private fun HomeGuard.key(code: Int, action: Int, repeat: Int = 0) = onKey(code, action, repeat)

    private fun HomeGuard.window(packageName: String?, className: String?, at: Long = 0L) =
        onWindow(packageName, className, at)

    private fun HomeGuard.press(code: Int): HomeAction {
        val down = key(code, KeyEvent.ACTION_DOWN)
        val up = key(code, KeyEvent.ACTION_UP)
        assertEquals(down.consumed, up.consumed, "down and up go the same way")
        return if (down.action != HomeAction.None) down.action else up.action
    }

    private fun HomeGuard.assistantResults(at: Long = 0L) {
        window(ASSISTANT, ASSISTANT_PANEL, at)
        window(GoogleTv.PACKAGE, GoogleTv.GATEWAY, at)
        window(GoogleTv.PACKAGE, GoogleTv.HOME, at)
    }

    private fun exit(reason: Int, importance: Int = RunningAppProcessInfo.IMPORTANCE_FOREGROUND, at: Long = NOW_WALL) =
        ProcessExit(reason, importance, at)

    private companion object {
        const val CUE = "app.cue.launcher.tv.debug"
        const val CUE_ACTIVITY = "app.cue.launcher.tv.HomeActivity"
        const val NETFLIX = "com.netflix.ninja"
        const val NETFLIX_ACTIVITY = "com.netflix.ninja.MainActivity"
        const val TV_INPUT = "com.android.tv"
        const val TV_INPUT_ACTIVITY = "com.android.tv.MainActivity"
        const val ASSISTANT = "com.google.android.katniss"
        const val ASSISTANT_PANEL = "android.widget.FrameLayout"
        const val SYSTEM_UI = "com.android.systemui"
        const val SETTINGS = "com.android.tv.settings"
        const val DREAM = "com.google.android.apps.tv.dreamx"
        const val PANE = "android.widget.FrameLayout"
        const val MINUTE = 60_000L
        const val BOOTED_WALL = 1_800_000_000_000L
        const val NOW_WALL = BOOTED_WALL + 600_000L
        const val FOREGROUND_SERVICE = 125
        const val KEYS = 1_000_000
        const val KEYS_BUDGET_MILLIS = 2_000L
        const val NANOS_PER_MILLI = 1_000_000L
    }
}
