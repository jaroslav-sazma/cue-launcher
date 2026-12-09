package app.cue.launcher.tv.home

import app.cue.launcher.tv.R
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.home.LauncherHome.Companion.STORE
import app.cue.launcher.tv.home.LauncherHome.Companion.YOUTUBE
import app.cue.launcher.tv.home.RowFiltersTest.Companion.NETFLIX
import app.cue.launcher.tv.homeservice.pressTimeOf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

// Home and 2× Home: 01-UX-CHOVANI.md §10, 03-IMPLEMENTACE.md §6.
class HomePressTest {

    @ParameterizedTest(name = "a second press {0} ms after the first relaunches: {1}")
    @CsvSource("0, true", "1, true", "449, true", "450, false", "2000, false", "-5, false")
    fun `two presses are a double press only inside the window`(gap: Long, double: Boolean) {
        val memory = LaunchMemory()
        memory.record(LaunchKind.App, NETFLIX, started())

        assertNull(memory.press(atMillis = 10_000L))
        val again = memory.press(atMillis = 10_000L + gap)

        assertEquals(double, again != null)
        assertEquals(450L, TvTokens.Behavior.DOUBLE_HOME_MS)
    }

    // The TCL held three presses 4–6 s apart for the screen stopped under its screensaver and handed
    // them over together once it ended.
    @Test
    fun `presses seconds apart delivered together count at their own times and never relaunch`() {
        val home = LauncherHome()
        home.state.launch(home.app(YOUTUBE))
        home.state.onStop(interactive = true)
        val delivered = 30_000L

        val outcomes = listOf(10_000L, 14_500L, 20_000L).map { pressed ->
            home.state.onNewIntent(MAIN, atMillis = pressTimeOf(pressed, delivered), returning = false)
        }

        assertFalse(HomeOutcome.Relaunched in outcomes)
        assertEquals(emptyList<String>(), home.actions.relaunched)
    }

    @Test
    fun `a double press delivered late still relaunches`() {
        val home = LauncherHome()
        home.state.launch(home.app(YOUTUBE))
        home.state.onStop(interactive = true)
        val delivered = 30_000L

        home.state.onNewIntent(MAIN, atMillis = pressTimeOf(10_000L, delivered), returning = false)
        val second = home.state.onNewIntent(MAIN, atMillis = pressTimeOf(10_300L, delivered), returning = false)

        assertEquals(HomeOutcome.Relaunched, second)
        assertEquals(listOf(YOUTUBE), home.actions.relaunched)
    }

    @ParameterizedTest(name = "pressed at {0}, now {1}: counts at {2}")
    @CsvSource("0, 5000, 5000", "-1, 5000, 5000", "4000, 5000, 4000", "5000, 5000, 5000", "9000, 5000, 5000")
    fun `a start counts at its press's time, or its arrival's without one or with one yet to come`(
        pressedAt: Long,
        now: Long,
        counted: Long,
    ) {
        assertEquals(counted, pressTimeOf(pressedAt, now))
    }

    @Test
    fun `a press that relaunched starts the count anew, so a third quick press is a first one`() {
        val memory = LaunchMemory()
        memory.record(LaunchKind.App, NETFLIX, started())

        memory.press(atMillis = 0L)
        val second = memory.press(atMillis = 200L)
        val third = memory.press(atMillis = 400L)

        assertEquals(NETFLIX, second?.key)
        assertNull(third)
    }

    @Test
    fun `without a launch a quick second press is just another Home`() {
        val home = LauncherHome()
        home.focusDock(YOUTUBE)

        val first = home.state.onHomeIntent(returning = true, atMillis = 0L)
        home.land()
        val second = home.state.onHomeIntent(returning = true, atMillis = 100L)

        assertEquals(HomeOutcome.Reset, first)
        assertEquals(HomeOutcome.AlreadyAtStart, second)
        assertEquals(emptyList<String>(), home.actions.relaunched)
    }

    @Test
    fun `2x Home relaunches the title last opened from Continue, after the first press reset the screen`() {
        val home = LauncherHome()
        home.focusContinue("n2")
        home.state.openContinue(home.title("n2"))
        home.state.onStop(interactive = true)

        val first = home.state.onHomeIntent(returning = true, atMillis = 5_000L)
        val second = home.state.onHomeIntent(returning = true, atMillis = 5_300L)

        assertEquals(HomeOutcome.Reset, first)
        assertEquals(HomeOutcome.Relaunched, second)
        assertEquals(listOf("n2"), home.actions.relaunched)
        assertEquals(TvPage.Home, home.state.page)
    }

    @Test
    fun `presses further apart than the window never relaunch`() {
        val home = LauncherHome()
        home.state.launch(home.app(YOUTUBE))

        home.state.onHomeIntent(returning = true, atMillis = 0L)
        home.state.onHomeIntent(returning = true, atMillis = 450L)
        home.state.onHomeIntent(returning = true, atMillis = 1_000L)

        assertEquals(emptyList<String>(), home.actions.relaunched)
    }

    @Test
    fun `the home service's rescue is no press, it neither resets the screen nor counts toward 2x Home`() {
        val home = LauncherHome()
        home.state.launch(home.app(YOUTUBE))
        home.state.selectPage(TvPage.Apps)

        val rescued = home.state.onNewIntent(MAIN, atMillis = 1_000L, returning = true, rescue = true)
        val first = home.state.onNewIntent(MAIN, atMillis = 1_200L, returning = true)

        assertNull(rescued)
        assertEquals(HomeOutcome.Reset, first)
        assertEquals(emptyList<String>(), home.actions.relaunched)
        assertEquals(HomeOutcome.Relaunched, home.state.onNewIntent(MAIN, atMillis = 1_400L, returning = true))
        assertEquals(listOf(YOUTUBE), home.actions.relaunched)
    }

    @Test
    fun `every kind of launch is what 2x Home starts again`() {
        val home = LauncherHome()
        val launches = listOf(
            LaunchKind.Continue to "j1" to { home.state.openContinue(home.title("j1")) },
            LaunchKind.News to "c1" to { home.state.openNews(home.news("c1")) },
            LaunchKind.App to YOUTUBE to { home.state.launch(home.app(YOUTUBE)) },
            LaunchKind.StoreSearch to LaunchKind.StoreSearch.name to { home.state.openStoreSearch() },
            LaunchKind.Search to LaunchKind.Search.name to { home.state.onHeaderOk(HeaderItem.Search) },
        )

        launches.forEach { (expected, launch) ->
            launch()
            assertEquals(expected.first, home.state.launches.last?.kind)
            assertEquals(expected.second, home.state.launches.last?.key)
        }
        home.state.showDockOptions(home.app(NETFLIX))
        home.state.choose(requireNotNull(home.state.options), AppOption.Launch)
        assertEquals(NETFLIX, home.state.launches.last?.key)
        assertEquals(listOf("j1", "c1", YOUTUBE, STORE, "GlobalSearch", NETFLIX), home.actions.launched)
    }

    @Test
    fun `a title watched to the end leaves Watch Next and is no longer resumed by 2x Home`() {
        val home = LauncherHome()
        home.state.openContinue(home.title("j1"))

        home.state.acceptContinue(
            allRead(home.titles.filterNot { it.key == "j1" }),
            permanentlyDenied = false,
            hidden = emptyMap(),
        )
        home.state.onHomeIntent(returning = true, atMillis = 0L)
        val second = home.state.onHomeIntent(returning = true, atMillis = 100L)

        assertNull(home.state.launches.last)
        assertEquals(HomeOutcome.AlreadyAtStart, second)
        assertEquals(emptyList<String>(), home.actions.relaunched)
    }

    @Test
    fun `a title still in Watch Next stays, and so does an app whatever Watch Next does`() {
        val home = LauncherHome()
        home.state.openContinue(home.title("j1"))
        home.state.acceptContinue(
            allRead(home.titles.reversed()),
            permanentlyDenied = false,
            hidden = emptyMap(),
        )
        assertEquals("j1", home.state.launches.last?.key)

        home.state.launch(home.app(YOUTUBE))
        home.state.acceptContinue(allRead(emptyList()), permanentlyDenied = false, hidden = emptyMap())
        assertEquals(YOUTUBE, home.state.launches.last?.key)
    }

    @Test
    fun `a relaunch that fails says so and forgets the launch`() {
        val home = LauncherHome()
        home.state.openNews(home.news("w2"))
        home.actions.relaunchWorks = false

        home.state.onHomeIntent(returning = true, atMillis = 0L)
        val second = home.state.onHomeIntent(returning = true, atMillis = 100L)

        assertEquals(HomeOutcome.Relaunched, second)
        assertEquals(home.actions.string(R.string.tv_toast_open_failed), home.state.toast.message?.text)
        assertNull(home.state.launches.last)
    }

    @Test
    fun `Home at the start says it is already there and changes nothing`() {
        val home = LauncherHome()
        home.focusContinue("n1")

        val outcome = home.state.onHomeIntent(returning = true, atMillis = 0L)

        assertEquals(HomeOutcome.AlreadyAtStart, outcome)
        assertEquals(home.actions.string(R.string.tv_toast_home_at_start), home.state.toast.message?.text)
        assertSame(home.state.row.requesterFor("n1"), home.state.focus.pending?.requester)
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        "on another card",
        "with the Continue filter active",
        "with a panel open",
        "in the header",
        "on another page",
        "on the filter card",
        "back from an app",
    )
    fun `Home anywhere but at the start resets quietly`(where: String) {
        val home = LauncherHome()
        home.focusContinue("n1")
        when (where) {
            "on another card" -> home.focusContinue("j1")
            "with the Continue filter active" -> {
                home.state.row.applyFilter(ContinueFilter.Service(NETFLIX))
                home.focusContinue("n1")
            }
            "with a panel open" -> home.state.showContinueOptions(home.title("n1"))
            "in the header" -> home.state.headerHasFocus = true
            "on another page" -> home.state.selectPage(TvPage.Apps)
            "on the filter card" -> home.focusContinueFilter()
            "back from an app" -> home.state.onStop(interactive = true)
        }

        val outcome = home.state.onHomeIntent(returning = true, atMillis = 0L)

        assertEquals(HomeOutcome.Reset, outcome)
        assertNull(home.state.toast.message)
        assertEquals(TvPage.Home, home.state.page)
        assertEquals(ContinueFilter.All, home.state.row.filter)
    }

    @Test
    fun `once the screen is back in front Home at the start says so again`() {
        val home = LauncherHome()
        home.focusContinue("n1")
        home.state.onStop(interactive = true)
        home.state.onResume()

        assertEquals(HomeOutcome.AlreadyAtStart, home.state.onHomeIntent(returning = true, atMillis = 0L))
    }

    @Test
    fun `without a Continue card the start is the dock's first tile`() {
        val home = LauncherHome()
        home.state.acceptContinue(allRead(emptyList()), permanentlyDenied = false, hidden = emptyMap())
        home.focusDock(NETFLIX)

        assertEquals(HomeOutcome.AlreadyAtStart, home.state.onHomeIntent(returning = true, atMillis = 0L))
        home.focusDock(YOUTUBE)
        assertEquals(HomeOutcome.Reset, home.state.onHomeIntent(returning = true, atMillis = 5_000L))
    }
}

private const val MAIN = "android.intent.action.MAIN"
