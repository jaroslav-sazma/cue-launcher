package app.cue.launcher.tv.home

import app.cue.launcher.tv.continuewatching.ContinueKind
import app.cue.launcher.tv.continuewatching.ContinueState
import app.cue.launcher.tv.home.RowFiltersTest.Companion.NETFLIX
import app.cue.launcher.tv.home.RowFiltersTest.Companion.continueItem
import app.cue.launcher.tv.news.genreChoicesOf
import app.cue.launcher.tv.news.item
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

// The derivations the rows and panels read on every step and every frame are made once per change of
// their input (CONTRIBUTING, TV performance): the same input hands back the same instance.
class DerivationMemoTest {

    @Test
    fun `another Continue filter keeps the panel's options, a new read derives them anew`() {
        val home = TvHomeStateFixture.home()
        val options = home.row.filterOptions

        home.row.applyFilter(ContinueFilter.Short)
        home.row.applyFilter(ContinueFilter.All)

        assertSame(options, home.row.filterOptions)
        val read = listOf(continueItem("n9", NETFLIX, "Netflix", ContinueKind.Movie, remainingMinutes = 5))
        home.row.accept(ContinueState.Items(read), permanentlyDenied = false)
        assertNotSame(options, home.row.filterOptions)
        assertEquals(1, home.row.filterOptions.first().count)
    }

    @Test
    fun `another News genre keeps the genres, the options and Discover's rows`() {
        val home = TvHomeStateFixture.home()
        val choices = home.feed.genres.choices
        val options = home.feed.options
        val rows = home.discover.rows

        home.feed.choose("crime")

        assertEquals(listOf("c"), home.news.cardKeys)
        assertSame(choices, home.feed.genres.choices)
        assertSame(options, home.feed.options)
        assertSame(rows, home.discover.rows)
    }

    @Test
    fun `the same titles read again do not rebuild Discover's rows`() {
        val home = TvHomeStateFixture.home()
        val rows = home.discover.rows

        home.feed.accept(NewsInput(listOf(item("a", "comedy"), item("b", "comedy"), item("c", "crime"))))

        assertSame(rows, home.discover.rows)
    }

    @Test
    fun `a poster row takes its keys once per list`() {
        val home = TvHomeStateFixture.home()

        assertSame(home.news.cardKeys, home.news.cardKeys)
        assertEquals(listOf("a", "b"), home.news.cardKeys)
    }

    @Test
    fun `options over counted genres are the options over the titles`() {
        val items = listOf(item("a", "comedy", "drama"), item("b", "comedy"), item("c", "crime"))

        assertEquals(
            newsFilterOptions(items, default = "comedy"),
            newsFilterOptions(items.size, genreChoicesOf(items), default = "comedy"),
        )
    }

    @Test
    fun `the news focus follows the card in focus as it is read, and its backdrop waits for the dwell`() {
        val home = TvHomeStateFixture.home()
        val titles = listOf("a", "b").map { item(it, "comedy").copy(backdropUrl = "$it.png") }
        home.feed.accept(NewsInput(titles))
        home.homeArea = HomeArea.News
        home.news.onFocused("a")
        val dwell = NewsDwell()
        val focus = NewsFocus(home, dwell)

        dwell.follow("a")
        assertEquals("a", focus.item?.key)
        assertNull(focus.backdrop)
        dwell.elapsed("a")
        assertEquals(BackdropImage.News("a.png"), focus.backdrop)

        home.news.onFocused("b")
        assertEquals("b", focus.item?.key)
        assertNull(focus.backdrop)
    }
}
