package app.cue.launcher.tv.apps

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class DockOrderTest {

    @Test
    fun `the default dock is the installed part of the default list, in the default order`() {
        val installed = setOf(YOUTUBE, "com.android.tv.settings", NETFLIX, DISNEY)

        assertEquals(listOf(NETFLIX, YOUTUBE, DISNEY), defaultDock(installed))
    }

    @Test
    fun `a TV with none of the default apps starts with an empty dock`() {
        assertEquals(emptyList<String>(), defaultDock(setOf("com.android.vending")))
    }

    @Test
    fun `an uninstalled app drops out of the dock silently, the rest keep their order`() {
        assertEquals(listOf(YOUTUBE, DISNEY), visibleDock(listOf(NETFLIX, YOUTUBE, DISNEY), setOf(DISNEY, YOUTUBE)))
    }

    @Test
    fun `a stored duplicate shows once`() {
        assertEquals(listOf(NETFLIX, YOUTUBE), visibleDock(listOf(NETFLIX, YOUTUBE, NETFLIX), setOf(NETFLIX, YOUTUBE)))
    }

    @Test
    fun `an added app goes to the end, and an app already there is not added twice`() {
        val dock = listOf(NETFLIX, YOUTUBE)

        assertEquals(listOf(NETFLIX, YOUTUBE, DISNEY), dock.addedToDock(DISNEY))
        assertEquals(dock, dock.addedToDock(NETFLIX))
    }

    @Test
    fun `removing keeps the others in their order`() {
        assertEquals(listOf(NETFLIX, DISNEY), listOf(NETFLIX, YOUTUBE, DISNEY).removedFromDock(YOUTUBE))
    }

    @Test
    fun `a move swaps with the neighbour in that direction`() {
        val dock = listOf(NETFLIX, YOUTUBE, DISNEY)

        assertEquals(listOf(YOUTUBE, NETFLIX, DISNEY), dock.movedInDock(YOUTUBE, -1))
        assertEquals(listOf(NETFLIX, DISNEY, YOUTUBE), dock.movedInDock(YOUTUBE, 1))
    }

    @Test
    fun `a move past either end changes nothing`() {
        val dock = listOf(NETFLIX, YOUTUBE, DISNEY)

        assertEquals(dock, dock.movedInDock(NETFLIX, -1))
        assertEquals(dock, dock.movedInDock(DISNEY, 1))
        assertEquals(dock, dock.movedInDock("not.in.dock", 1))
    }

    @Test
    fun `move mode walks the app to the end and stops there`() {
        val dock = listOf(NETFLIX, YOUTUBE, DISNEY)

        val moved = DockMove(NETFLIX, dock).by(1).by(1).by(1)

        assertEquals(listOf(YOUTUBE, DISNEY, NETFLIX), moved.current)
        assertEquals(2, moved.position)
    }

    @Test
    fun `move mode that comes back to its place leaves the order as it was`() {
        val dock = listOf(NETFLIX, YOUTUBE, DISNEY)

        assertEquals(dock, DockMove(YOUTUBE, dock).by(1).by(-1).current)
    }

    @Test
    fun `an app leaving the dock mid-move drops out of the edited order`() {
        val moved = DockMove(NETFLIX, listOf(NETFLIX, YOUTUBE, DISNEY)).by(1)

        val over = moved.over(listOf(NETFLIX, DISNEY))

        assertEquals(listOf(NETFLIX, DISNEY), over?.current)
        assertEquals(0, over?.position)
    }

    @Test
    fun `an app coming back mid-move joins the edited order at the end`() {
        val moved = DockMove(NETFLIX, listOf(NETFLIX, DISNEY)).by(1)

        assertEquals(listOf(DISNEY, NETFLIX, YOUTUBE), moved.over(listOf(NETFLIX, YOUTUBE, DISNEY))?.current)
    }

    @Test
    fun `the move ends when the moved app leaves the dock`() {
        assertNull(DockMove(NETFLIX, listOf(NETFLIX, YOUTUBE)).over(listOf(YOUTUBE)))
    }

    @Test
    fun `a saved move puts the app at its new index among the stored others`() {
        assertEquals(listOf(YOUTUBE, NETFLIX, DISNEY), listOf(NETFLIX, YOUTUBE, DISNEY).placedAt(NETFLIX, 1))
        assertEquals(listOf(YOUTUBE, DISNEY, NETFLIX), listOf(NETFLIX, YOUTUBE, DISNEY).placedAt(NETFLIX, 9))
    }

    @Test
    fun `a saved move never brings back an app the stored dock no longer has`() {
        assertEquals(listOf(YOUTUBE, DISNEY), listOf(YOUTUBE, DISNEY).placedAt(NETFLIX, 0))
    }

    @Test
    fun `a removed item hands focus to the one now at its index`() {
        assertEquals(DISNEY, neighbourAfterRemoval(listOf(NETFLIX, YOUTUBE, DISNEY, ALL), YOUTUBE))
    }

    @Test
    fun `the last app removed hands focus to the All apps tile`() {
        assertEquals(ALL, neighbourAfterRemoval(listOf(NETFLIX, YOUTUBE, ALL), YOUTUBE))
        assertEquals(ALL, neighbourAfterRemoval(listOf(NETFLIX, ALL), NETFLIX))
    }

    @Test
    fun `the last item of a row hands focus to the one before it`() {
        assertEquals(YOUTUBE, neighbourAfterRemoval(listOf(NETFLIX, YOUTUBE, DISNEY), DISNEY))
    }

    @Test
    fun `a row left empty has no neighbour`() {
        assertNull(neighbourAfterRemoval(listOf(NETFLIX), NETFLIX))
    }

    private companion object {
        const val NETFLIX = "com.netflix.ninja"
        const val YOUTUBE = "com.google.android.youtube.tv"
        const val DISNEY = "com.disney.disneyplus"
        const val ALL = "all-apps"
    }
}
