package app.cue.launcher.feature.reader

import app.cue.launcher.data.reader.db.TabEntity
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// The resource reader_spoken_pair, as both languages have it.
internal const val SPOKEN_PAIR = "%1\$s, %2\$s"

internal fun TabBarUi.Companion.of(tabs: List<TabEntity>, selected: Long?): TabBarUi = of(tabs, selected, SPOKEN_PAIR)

// The tab bar's model: the label for the bar and the menu, what a screen reader says, the monogram
// until the icon is there, which moves each tab offers, and Articles when the selected tab is gone.
class TabBarUiTest {

    private val tabs = listOf(
        TabEntity(id = 4, url = "https://www.scores.example/", title = "Výsledky", position = 0),
        TabEntity(id = 2, url = "https://news.example.net/", title = null, position = 1),
        TabEntity(id = 7, url = "https://www.reviews.example/", title = null, position = 2),
    )

    @Test
    fun `a screen reader says what the bar shows, then the page's title when there is one`() {
        val bar = TabBarUi.of(tabs, null)
        assertEquals(
            listOf("scores.example, Výsledky", "news.example.net", "reviews.example"),
            bar.tabs.map { it.spoken },
        )
        assertEquals(listOf("S", "N", "R"), bar.tabs.map { it.monogram })
        assertEquals(listOf("scores.example", "news.example.net", "reviews.example"), bar.tabs.map { it.host })
    }

    @Test
    fun `the bar labels a tab by its saved address's host without www, never by the page's title`() {
        val bar = TabBarUi.of(tabs, null)
        assertEquals(listOf("scores.example", "news.example.net", "reviews.example"), bar.tabs.map { it.label })
        assertEquals("Scores", TabBarUi.labelOf(custom = " Scores ", host = "scores.example"))
        assertEquals("scores.example", TabBarUi.labelOf(custom = " ", host = "scores.example"))
    }

    @Test
    fun `a tab's own name labels it in the bar and starts what a screen reader says`() {
        val named = tabs.mapIndexed { index, tab ->
            when (index) {
                0 -> tab.copy(name = "Scores")
                1 -> tab.copy(name = "News", title = "News")
                else -> tab
            }
        }
        val bar = TabBarUi.of(named, null)

        assertEquals(listOf("Scores", "News", "reviews.example"), bar.tabs.map { it.label })
        assertEquals(listOf("Scores, Výsledky", "News", "reviews.example"), bar.tabs.map { it.spoken })
        assertEquals(listOf("Scores", "News", null), bar.tabs.map { it.custom })
    }

    @Test
    fun `a blank page title, or one the label already says, is not said again`() {
        assertEquals("reviews.example", TabBarUi.spokenOf("reviews.example", " ", SPOKEN_PAIR))
        assertEquals("reviews.example", TabBarUi.spokenOf("reviews.example", null, SPOKEN_PAIR))
        assertEquals("reviews.example", TabBarUi.spokenOf("reviews.example", "reviews.example", SPOKEN_PAIR))
        assertEquals("reviews.example, Reviews", TabBarUi.spokenOf("reviews.example", "Reviews", SPOKEN_PAIR))
        assertEquals("Reviews - reviews.example", TabBarUi.spokenOf("reviews.example", "Reviews", "%2\$s - %1\$s"))
    }

    @Test
    fun `the first tab does not move left and the last does not move right`() {
        val bar = TabBarUi.of(tabs, null)
        assertEquals(listOf(false, true, true), bar.tabs.map { it.canMoveLeft })
        assertEquals(listOf(true, true, false), bar.tabs.map { it.canMoveRight })
        val single = TabBarUi.of(tabs.take(1), null).tabs.single()
        assertFalse(single.canMoveLeft)
        assertFalse(single.canMoveRight)
    }

    @Test
    fun `the selected tab is kept while it is there, Articles otherwise`() {
        assertEquals(2L, TabBarUi.of(tabs, 2).selected)
        assertNull(TabBarUi.of(tabs, 9).selected)
        assertNull(TabBarUi.of(tabs, null).selected)
        assertNull(TabBarUi.of(emptyList(), 2).selected)
    }

    @Test
    fun `a tab just added stays selected until its list comes, and one that went falls back`() {
        val gone = GoneTabs()
        val added = TabEntity(id = 9, url = "https://added.example/", position = 3)

        assertFalse(gone.gone(tabs, 4))
        assertFalse(gone.gone(tabs, 9))
        assertFalse(gone.gone(tabs + added, 9))
        assertTrue(gone.gone(tabs, 9))
        assertFalse(gone.gone(tabs, null))
    }

    @Test
    fun `a tab missing from the first list after a restore is gone`() {
        assertTrue(GoneTabs().gone(tabs, 9))
    }

    @Test
    fun `the order is the tabs' order`() {
        assertEquals(listOf(4L, 2L, 7L), TabBarUi.of(tabs, null).tabs.map { it.id })
        assertEquals("https://www.reviews.example/", TabBarUi.of(tabs, null).tab(7)?.url)
    }
}
