package app.cue.launcher.tv.home

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class AppOptionsTest {

    private val dockKeys = listOf(NETFLIX, YOUTUBE, DISNEY, DOCK_ALL_APPS_KEY)

    @Test
    fun `a dock app offers move, remove and adding another, then cancel`() {
        assertEquals(
            listOf(AppOption.Move, AppOption.RemoveFromDock, AppOption.AddApp, AppOption.Cancel),
            optionsFor(OptionsOrigin.Dock(YOUTUBE), inDock = true),
        )
    }

    @Test
    fun `a grid app offers launch and the dock toggle its state calls for, then cancel`() {
        assertEquals(
            listOf(AppOption.Launch, AppOption.AddToDock, AppOption.Cancel),
            optionsFor(OptionsOrigin.Grid(YOUTUBE), inDock = false),
        )
        assertEquals(
            listOf(AppOption.Launch, AppOption.RemoveFromDock, AppOption.Cancel),
            optionsFor(OptionsOrigin.Grid(YOUTUBE), inDock = true),
        )
    }

    @Test
    fun `every panel ends with cancel`() {
        listOf(OptionsOrigin.Dock(YOUTUBE), OptionsOrigin.Grid(YOUTUBE)).forEach { origin ->
            listOf(true, false).forEach { inDock ->
                assertEquals(AppOption.Cancel, optionsFor(origin, inDock).last())
            }
        }
    }

    @Test
    fun `removing a dock app hands focus to its neighbour`() {
        assertEquals(
            FocusAfter.DockItem(DISNEY),
            focusAfter(AppOption.RemoveFromDock, OptionsOrigin.Dock(YOUTUBE), dockKeys),
        )
    }

    @Test
    fun `removing the last dock app hands focus to the All apps tile`() {
        assertEquals(
            FocusAfter.DockItem(DOCK_ALL_APPS_KEY),
            focusAfter(AppOption.RemoveFromDock, OptionsOrigin.Dock(DISNEY), dockKeys),
        )
    }

    @Test
    fun `moving or cancelling keeps focus on the same dock app`() {
        listOf(AppOption.Move, AppOption.Cancel).forEach { option ->
            assertEquals(FocusAfter.DockItem(YOUTUBE), focusAfter(option, OptionsOrigin.Dock(YOUTUBE), dockKeys))
        }
    }

    @Test
    fun `adding an app from the dock opens the grid at its first app`() {
        assertEquals(FocusAfter.FirstApp, focusAfter(AppOption.AddApp, OptionsOrigin.Dock(YOUTUBE), dockKeys))
    }

    @Test
    fun `every grid action keeps focus on the same tile`() {
        AppOption.entries.forEach { option ->
            assertEquals(FocusAfter.GridItem(YOUTUBE), focusAfter(option, OptionsOrigin.Grid(YOUTUBE), dockKeys))
        }
    }

    private companion object {
        const val NETFLIX = "com.netflix.ninja"
        const val YOUTUBE = "com.google.android.youtube.tv"
        const val DISNEY = "com.disney.disneyplus"
    }
}
