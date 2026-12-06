package app.cue.launcher.tv.home

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RowDimmingTest {

    private fun lit(focused: HomeArea, ghost: Anchor? = null, filtering: FilterRow? = null): Set<HomeArea> =
        HomeArea.entries.filterNot { homeRowDimmed(it, focused, ghost, filtering) }.toSet()

    @Test
    fun `only the row focus is in stays lit`() {
        assertEquals(setOf(HomeArea.Continue), lit(focused = HomeArea.Continue))
        assertEquals(setOf(HomeArea.Dock), lit(focused = HomeArea.Dock))
        assertEquals(setOf(HomeArea.News), lit(focused = HomeArea.News))
    }

    @Test
    fun `with focus in the header the anchor's row stands for it`() {
        val ghost = Anchor(AnchorArea.Dock, "com.example.app")

        assertEquals(setOf(HomeArea.Dock), lit(focused = HomeArea.Continue, ghost = ghost))
    }

    @Test
    fun `the filter panel lights the row it filters, whatever holds the anchor`() {
        val ghost = Anchor(AnchorArea.Continue, "card")

        assertEquals(setOf(HomeArea.News), lit(focused = HomeArea.Continue, ghost = ghost, filtering = FilterRow.News))
        assertEquals(setOf(HomeArea.Continue), lit(focused = HomeArea.News, filtering = FilterRow.Continue))
    }

    @Test
    fun `an anchor on another page dims every Home row`() {
        assertEquals(emptySet<HomeArea>(), lit(focused = HomeArea.Continue, ghost = Anchor(AnchorArea.Grid, "app")))
    }

    @Test
    fun `Discover dims every row but the focused one`() {
        val dimmed = (0..2).map { discoverRowDimmed("row$it", it, activeIndex = 1, ghost = null) }

        assertEquals(listOf(true, false, true), dimmed)
    }

    @Test
    fun `Discover with focus in the header lights the anchor's row`() {
        val ghost = Anchor(AnchorArea.Discover, "row2")

        val dimmed = (0..2).map { discoverRowDimmed("row$it", it, activeIndex = 0, ghost = ghost) }

        assertEquals(listOf(true, true, false), dimmed)
    }
}
