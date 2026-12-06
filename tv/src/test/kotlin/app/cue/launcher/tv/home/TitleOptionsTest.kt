package app.cue.launcher.tv.home

import app.cue.launcher.tv.home.RowFiltersTest.Companion.NETFLIX
import app.cue.launcher.tv.home.RowFiltersTest.Companion.continueItem
import app.cue.launcher.tv.news.item
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TitleOptionsTest {

    @Test
    fun `a Continue card offers resume, its service as a filter and as an app, hiding, then cancel`() {
        assertEquals(
            listOf(
                TitleOption.Resume,
                TitleOption.OnlyService,
                TitleOption.OpenApp,
                TitleOption.HideContinue,
                TitleOption.Cancel,
            ),
            titleOptionsFor(TitleOrigin.Continue(continueItem("a", NETFLIX, "Netflix"))),
        )
    }

    @Test
    fun `a news card on Home also offers the genre filter, one on Discover does not`() {
        assertEquals(
            listOf(TitleOption.OpenIn, TitleOption.HideTitle, TitleOption.GenreFilter, TitleOption.Cancel),
            titleOptionsFor(TitleOrigin.News(item("1"), discoverRow = null)),
        )
        assertEquals(
            listOf(TitleOption.OpenIn, TitleOption.HideTitle, TitleOption.Cancel),
            titleOptionsFor(TitleOrigin.News(item("1"), discoverRow = "comedy")),
        )
    }

    @Test
    fun `the options name the title's service, or its package when it has no label`() {
        assertEquals("Netflix", TitleOrigin.Continue(continueItem("a", NETFLIX, "Netflix")).service)
        assertEquals(NETFLIX, TitleOrigin.Continue(continueItem("a", NETFLIX, label = null)).service)
        assertEquals("Netflix", TitleOrigin.News(item("1"), discoverRow = null).service)
    }
}
