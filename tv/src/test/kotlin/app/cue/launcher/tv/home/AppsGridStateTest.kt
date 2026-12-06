package app.cue.launcher.tv.home

import app.cue.launcher.tv.apps.TvApp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class AppsGridStateTest {

    @Test
    fun `a refresh that inserts an app at index 0 keeps focus on the same app`() {
        val grid = AppsGridState()
        grid.accept(apps("b", "c", "d"))
        grid.onFocused("c")
        grid.hasFocus = true

        grid.accept(apps("a", "b", "c", "d"))

        assertEquals("c", grid.rememberedKey)
        // Asked again only to bring the app into view at its new place, never another app.
        assertEquals("c", grid.pendingFocus)
    }

    @Test
    fun `a focused app that vanished hands focus to the app now at its index`() {
        val grid = AppsGridState()
        grid.accept(apps("a", "b", "c"))
        grid.onFocused("b")
        grid.hasFocus = true

        grid.accept(apps("a", "c"))

        assertEquals("c", grid.rememberedKey)
        assertEquals("c", grid.pendingFocus)
    }

    @Test
    fun `a vanished app the focus is not on still moves the grid's memory`() {
        val grid = AppsGridState()
        grid.accept(apps("a", "b", "c"))
        grid.onFocused("c")
        grid.hasFocus = false

        grid.accept(apps("a", "b"))

        assertEquals("b", grid.rememberedKey)
        assertEquals("b", grid.entryKey())
        assertNull(grid.pendingFocus)
    }

    @Test
    fun `the last app gone hands memory to the search field`() {
        val grid = AppsGridState()
        grid.accept(apps("a"))
        grid.onFocused("a")

        grid.accept(emptyList())

        assertEquals(APPS_SEARCH_KEY, grid.rememberedKey)
    }

    @Test
    fun `the search field keeps its memory through any refresh`() {
        val grid = AppsGridState()
        grid.accept(apps("a", "b"))
        grid.onFocused(APPS_SEARCH_KEY)
        grid.hasFocus = true

        grid.accept(apps("b"))

        assertEquals(APPS_SEARCH_KEY, grid.rememberedKey)
        assertNull(grid.pendingFocus)
    }

    @Test
    fun `a grid never focused has no entry, and an entry never aims at a missing app`() {
        val grid = AppsGridState()
        grid.accept(apps("a", "b"))
        assertNull(grid.entryKey())

        grid.onFocused("gone")
        assertEquals("a", grid.entryKey())
    }

    private fun apps(vararg packages: String) = packages.map { TvApp(it, "$it.Main", it, 0L) }
}
