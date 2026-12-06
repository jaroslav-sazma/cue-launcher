package app.cue.launcher.tv.home

import app.cue.launcher.tv.R
import app.cue.launcher.tv.home.LauncherHome.Companion.YOUTUBE
import app.cue.launcher.tv.news.DISCOVER_ALL
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

// Play/Pause, 01-UX-CHOVANI.md §11: on a title it is OK, anywhere else it says where it works.
class PlayPauseTest {

    @Test
    fun `on a Continue card it resumes the title, as OK does`() {
        val home = LauncherHome()
        home.focusContinue("n2")

        home.state.onPlayPause()

        assertEquals(listOf("n2"), home.actions.launched)
        assertEquals(LaunchKind.Continue, home.state.launches.last?.kind)
        assertNull(home.state.toast.message)
    }

    @Test
    fun `on a News card it opens the title, as OK does`() {
        val home = LauncherHome()
        home.focusNews("w2")

        home.state.onPlayPause()

        assertEquals(listOf("w2"), home.actions.launched)
        assertNull(home.state.toast.message)
    }

    @Test
    fun `on a Discover card it opens the title`() {
        val home = LauncherHome()
        home.state.selectPage(TvPage.Discover)
        home.focusDiscover(DISCOVER_ALL, "c1")

        home.state.onPlayPause()

        assertEquals(listOf("c1"), home.actions.launched)
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(
        strings = ["the dock", "the Continue filter card", "the News filter card", "the header", "the Apps grid"],
    )
    fun `anywhere else it says it works on titles and opens nothing`(where: String) {
        val home = LauncherHome()
        home.focusContinue("n1")
        when (where) {
            "the dock" -> home.focusDock(YOUTUBE)
            "the Continue filter card" -> home.focusContinueFilter()
            "the News filter card" -> home.focusNewsFilter()
            "the header" -> home.state.headerHasFocus = true
            "the Apps grid" -> {
                home.state.selectPage(TvPage.Apps)
                home.focusGrid(YOUTUBE)
            }
        }

        home.state.onPlayPause()

        assertEquals(emptyList<String>(), home.actions.launched)
        assertEquals(home.actions.string(R.string.tv_toast_play_titles), home.state.toast.message?.text)
    }

    @Test
    fun `under a panel or in a dock move it does nothing at all`() {
        val home = LauncherHome()
        home.focusContinue("n1")
        home.state.showContinueOptions(home.title("n1"))
        home.state.onPlayPause()
        home.state.chooseTitle(requireNotNull(home.state.titleOptions), TitleOption.Cancel)
        home.focusDock(YOUTUBE)
        home.state.dock.startMove(YOUTUBE)

        home.state.onPlayPause()

        assertEquals(emptyList<String>(), home.actions.launched)
        assertNull(home.state.toast.message)
    }
}
