package app.cue.launcher.tv.home

import androidx.compose.animation.core.spring
import androidx.compose.runtime.MonotonicFrameClock
import app.cue.launcher.tv.continuewatching.ContinueState
import app.cue.launcher.tv.home.LauncherHome.Companion.YOUTUBE
import app.cue.launcher.tv.homeservice.isHomeReturn
import app.cue.launcher.tv.inputs.InputKind
import app.cue.launcher.tv.inputs.TvInput
import app.cue.launcher.tv.news.DISCOVER_ALL
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

// A return with the Home key from another app starts every row afresh; nothing else does.
class HomeReturnTest {

    @Test
    fun `Home back from another app starts every row at its first item and cuts to Home`() {
        val home = wandered()
        home.state.onStop(interactive = true)

        val outcome = home.state.onNewIntent(MAIN, atMillis = 0L, returning = true)

        val state = home.state
        assertEquals(HomeOutcome.Reset, outcome)
        assertEquals(TvPage.Home, state.page)
        assertEquals(1, state.pageCuts)
        assertEquals(1, state.returns)
        assertEquals("n1", state.row.rememberedKey)
        assertEquals("w1", state.news.rememberedKey)
        assertEquals(0, state.news.listState.firstVisibleItemIndex)
        assertEquals("tuner", state.inputs.rememberedKey)
        assertNull(state.dock.rememberedKey)
        assertEquals(0, state.dock.scroll.value)
        assertNull(state.grid.rememberedKey)
        assertNull(state.grid.lastApp)
        assertEquals(state.discover.rows.first().id, state.discover.activeRowId)
        state.discover.rows.forEach { row ->
            assertEquals(row.items.first().key, state.discover.rowState(row.id).rememberedKey)
        }
        assertEquals(COMEDY, state.feed.choice)
        assertSame(state.row.requesterFor("n1"), state.focus.pending?.requester)
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        "Home in the launcher",
        "the home service's rescue",
        "the launcher's entry in the app list",
        "Back",
        "Home waking the TV from standby",
        "the home service's Home marked as made in Cue",
        "a screensaver on the launcher that Home ended",
    )
    fun `other ways back keep the rows where they were`(way: String) {
        val home = wandered()
        when (way) {
            "Home in the launcher" -> home.state.onNewIntent(MAIN, atMillis = 0L, returning = true)
            "the home service's rescue" -> {
                home.state.onStop(interactive = true)
                home.state.onNewIntent(MAIN, atMillis = 0L, returning = true, rescue = true)
            }
            "the launcher's entry in the app list" -> {
                home.state.onStop(interactive = true)
                home.state.onNewIntent(MAIN, atMillis = 0L, returning = false)
            }
            "Back" -> {
                home.state.onStop(interactive = true)
                home.state.onResume()
                home.state.onBack()
            }
            "Home waking the TV from standby" -> {
                home.state.onStop(interactive = false)
                home.state.onNewIntent(MAIN, atMillis = 0L, returning = true)
            }
            "the home service's Home marked as made in Cue" -> {
                home.state.onStop(interactive = true)
                home.state.onNewIntent(MAIN, atMillis = 0L, returning = false)
            }
            "a screensaver on the launcher that Home ended" -> {
                home.state.onStop(interactive = true)
                home.state.onResume()
            }
        }

        val state = home.state
        assertEquals(0, state.pageCuts)
        assertEquals(0, state.returns)
        assertEquals("j2", state.row.rememberedKey)
        assertEquals("w2", state.news.rememberedKey)
        assertEquals("hdmi1", state.inputs.rememberedKey)
        assertEquals(YOUTUBE, state.dock.rememberedKey)
        assertEquals(DOCK_SCROLL, state.dock.scroll.value)
    }

    // Home over a screensaver that started over the launcher only ends it (HomeAction.Dismiss): no
    // intent reaches the screen, which stops and resumes as it was.
    @Test
    fun `a screensaver on the launcher that Home ended keeps the page, and the next Home is a first press`() {
        val home = wandered()
        home.state.launch(home.app(YOUTUBE))
        home.state.onStop(interactive = true)
        home.state.onResume()

        val state = home.state
        assertEquals(TvPage.Apps, state.page)
        assertEquals(YOUTUBE, state.grid.rememberedKey)
        assertEquals(HomeOutcome.Reset, state.onNewIntent(MAIN, atMillis = 10_000L, returning = false))
        assertEquals(TvPage.Home, state.page)
        assertEquals(0, state.returns)
        assertNull(state.toast.message)
        assertEquals(HomeOutcome.Relaunched, state.onNewIntent(MAIN, atMillis = 10_300L, returning = false))
    }

    // The Home key's intent, whether the system's or the home service's, carries the HOME category;
    // the launcher's entry in the app list carries LAUNCHER.
    @ParameterizedTest(name = "{0}, in Cue: {1} -> {2}")
    @CsvSource(
        "$HOME, false, true",
        "$HOME, true, false",
        "$LAUNCHER, false, false",
        "'', false, false",
    )
    fun `only a Home start the home service did not mark as made in Cue counts as a return`(
        category: String,
        inCue: Boolean,
        returning: Boolean,
    ) {
        // Intent.getCategories is null for an intent without any.
        val categories = category.takeIf(String::isNotEmpty)?.let(::setOf)

        assertEquals(returning, isHomeReturn(categories, inCue))
    }

    @Test
    fun `Home that wakes the TV does not say the screen was already at its start`() {
        val home = LauncherHome()
        home.focusContinue("n1")
        home.state.onStop(interactive = false)

        val outcome = home.state.onNewIntent(MAIN, atMillis = 0L, returning = true)

        assertEquals(HomeOutcome.Reset, outcome)
        assertNull(home.state.toast.message)
    }

    @Test
    fun `the press that brought the screen back still pairs with the next one for 2x Home`() {
        val home = wandered()
        home.state.openContinue(home.title("j2"))
        home.state.onStop(interactive = true)

        val first = home.state.onNewIntent(MAIN, atMillis = 5_000L, returning = true)
        val second = home.state.onNewIntent(MAIN, atMillis = 5_300L, returning = true)

        assertEquals(HomeOutcome.Reset, first)
        assertEquals(HomeOutcome.Relaunched, second)
        assertEquals(listOf("j2"), home.actions.relaunched)
        assertEquals("w1", home.state.news.rememberedKey)
    }

    @Test
    fun `a return to Home that was already shown needs no cut`() {
        val home = LauncherHome()
        home.focusNews("c1")
        home.state.onStop(interactive = true)

        home.state.onNewIntent(MAIN, atMillis = 0L, returning = true)

        assertEquals(0, home.state.pageCuts)
        assertEquals(1, home.state.returns)
        assertEquals("w1", home.state.news.rememberedKey)
        assertEquals(HomeArea.Continue, home.state.homeArea)
    }

    // Watch Next reloads once the screen has started again, after the reset: the title just watched
    // comes first, and Home and OK must pick it up.
    @Test
    fun `Watch Next reloading after the return takes Home's focus, still on its way, to the new first card`() {
        val home = wandered()
        home.state.onStop(interactive = true)
        home.state.onNewIntent(MAIN, atMillis = 0L, returning = true)

        home.state.acceptContinue(allRead(home.watched()), permanentlyDenied = false, hidden = emptyMap())

        val row = home.state.row
        assertEquals("j2", row.rememberedKey)
        assertEquals(0, row.listState.firstVisibleItemIndex)
        assertSame(row.requesterFor("j2"), home.state.focus.pending?.requester)
        home.land()
        assertEquals("j2", row.rememberedKey)
    }

    @Test
    fun `Watch Next reloading once Home's focus has landed moves it to the new first card`() {
        val home = wandered()
        home.state.onStop(interactive = true)
        home.state.onNewIntent(MAIN, atMillis = 0L, returning = true)
        home.land()

        home.state.acceptContinue(allRead(home.watched()), permanentlyDenied = false, hidden = emptyMap())

        assertEquals("j2", home.state.row.rememberedKey)
        assertEquals(PendingFocus.Card("j2"), home.state.row.pendingFocus)
        assertEquals(0, home.state.row.listState.firstVisibleItemIndex)
    }

    @Test
    fun `Home in the launcher holds the row's start through a reload as well`() {
        val home = LauncherHome()
        home.focusContinue("j2")
        home.state.onNewIntent(MAIN, atMillis = 0L, returning = true)
        home.land()

        home.state.acceptContinue(allRead(home.watched()), permanentlyDenied = false, hidden = emptyMap())

        assertEquals("j2", home.state.row.rememberedKey)
        assertEquals(PendingFocus.Card("j2"), home.state.row.pendingFocus)
    }

    @Test
    fun `once focus has stepped on, a reload keeps the card it stands on`() {
        val home = wandered()
        home.state.onStop(interactive = true)
        home.state.onNewIntent(MAIN, atMillis = 0L, returning = true)
        home.land()
        home.focusContinue("j1")

        home.state.acceptContinue(allRead(home.watched()), permanentlyDenied = false, hidden = emptyMap())

        assertFalse(home.state.row.atStart)
        assertEquals("j1", home.state.row.rememberedKey)
        assertNull(home.state.row.pendingFocus)
    }

    @Test
    fun `Watch Next emptying while Home's focus is on its way sends it to the dock`() {
        val home = wandered()
        home.state.onStop(interactive = true)
        home.state.onNewIntent(MAIN, atMillis = 0L, returning = true)

        home.state.acceptContinue(allRead(emptyList()), permanentlyDenied = false, hidden = emptyMap())

        val dock = home.state.dock
        assertEquals(HomeArea.Dock, home.state.homeArea)
        assertSame(dock.requesterFor(dock.keys.first()), home.state.focus.pending?.requester)
        home.land()
        assertEquals(dock.keys.first(), dock.rememberedKey)
    }

    @Test
    fun `Watch Next turning into the access card while Home's focus is on its way sends it to the card`() {
        val home = wandered()
        home.state.onStop(interactive = true)
        home.state.onNewIntent(MAIN, atMillis = 0L, returning = true)

        home.state.acceptContinue(ContinueState.NeedsPermission, permanentlyDenied = false, hidden = emptyMap())

        val row = home.state.row
        assertEquals(HomeArea.Continue, home.state.homeArea)
        assertSame(row.requesterFor(ContinueRowContent.PERMISSION_KEY), home.state.focus.pending?.requester)
    }

    // Only Continue watching holds its start: in the other rows a reload keeps the card focus stands
    // on, the first one too.
    @Test
    fun `the News and Inputs rows reloading after the return keep the card focus stands on`() {
        val home = wandered()
        home.state.onStop(interactive = true)
        home.state.onNewIntent(MAIN, atMillis = 0L, returning = true)

        home.state.acceptNews(NewsInput(listOf(home.news("w2"), home.news("w1"), home.news("c1"))))
        home.state.inputs.accept(INPUTS.reversed())

        assertTrue(home.state.news.atStart)
        assertEquals("w1", home.state.news.rememberedKey)
        assertNull(home.state.news.pendingFocus)
        assertEquals("tuner", home.state.inputs.rememberedKey)
        assertNull(home.state.inputs.pendingFocus)
    }

    @Test
    fun `a user rewound to the first input stays on it when the inputs reload`() {
        val home = LauncherHome()
        home.state.inputs.switch(true)
        home.state.inputs.accept(INPUTS)
        home.focusInput("hdmi1")
        home.state.inputs.rewind()
        home.focusInput("tuner")

        home.state.inputs.accept(INPUTS.reversed())

        assertTrue(home.state.inputs.atStart)
        assertEquals("tuner", home.state.inputs.rememberedKey)
        assertNull(home.state.inputs.pendingFocus)
    }

    @Test
    fun `a return snaps the layout into place, a change in the launcher slides`() = runTest {
        val clock = CountingClock()
        val collapse = HeroCollapse()
        val spec = spring<Float>()
        withContext(clock) {
            collapse.settle(collapsed = true, onHome = true, spec = spec, returns = 0)
            collapse.settle(collapsed = false, onHome = true, spec = spec, returns = 1)
            assertEquals(0, clock.frames)
            assertEquals(EXPANDED, collapse.progress.value)

            collapse.settle(collapsed = true, onHome = true, spec = spec, returns = 1)
        }

        assertTrue(clock.frames > 0)
        assertEquals(COLLAPSED, collapse.progress.value)
    }

    // Focus left far along every row and on the Apps page, with a News genre chosen.
    private fun wandered(): LauncherHome = LauncherHome().apply {
        state.feed.choose(COMEDY)
        state.inputs.switch(true)
        state.inputs.accept(INPUTS)
        focusInput("hdmi1")
        focusContinue("j2")
        focusNews("w2")
        state.news.listState.requestScrollToItem(1)
        val second = state.discover.rows[1]
        focusDiscover(second.id, second.items.last().key)
        focusDiscover(DISCOVER_ALL, "c1")
        focusDock(YOUTUBE)
        state.dock.scroll.dispatchRawDelta(DOCK_SCROLL.toFloat())
        state.selectPage(TvPage.Apps)
        land()
        focusGrid(YOUTUBE)
    }

    // Jellyfin's j2 watched last, so Watch Next puts it first.
    private fun LauncherHome.watched() = listOf(title("j2"), title("n1"), title("j1"), title("n2"))

    private class CountingClock : MonotonicFrameClock {
        var frames = 0
        private var nanos = 0L

        override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
            frames++
            nanos += FRAME_NANOS
            return onFrame(nanos)
        }
    }

    private companion object {
        const val MAIN = "android.intent.action.MAIN"
        const val HOME = "android.intent.category.HOME"
        const val LAUNCHER = "android.intent.category.LAUNCHER"
        const val COMEDY = "comedy"
        const val DOCK_SCROLL = 120
        const val FRAME_NANOS = 16_000_000L
        val INPUTS = listOf(
            TvInput("tuner", "Tuner", InputKind.Tuner, passthrough = false, packageName = "tv.tuner"),
            TvInput("hdmi1", "HDMI 1", InputKind.Hdmi, passthrough = true, packageName = "tv.input"),
        )
    }
}
