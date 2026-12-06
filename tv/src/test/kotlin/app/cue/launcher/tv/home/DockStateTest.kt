package app.cue.launcher.tv.home

import android.view.KeyEvent.ACTION_DOWN
import android.view.KeyEvent.ACTION_UP
import app.cue.launcher.tv.apps.TvApp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class DockStateTest {

    @Test
    fun `a focused tile that vanished hands memory and focus to the tile now at its index`() {
        val dock = DockState()
        dock.accept(apps(NETFLIX, YOUTUBE, DISNEY))
        dock.onFocused(YOUTUBE)
        dock.hasFocus = true

        dock.accept(apps(NETFLIX, DISNEY))

        assertEquals(DISNEY, dock.rememberedKey)
        assertEquals(DISNEY, dock.pendingFocus)
    }

    @Test
    fun `a vanished tile the focus is not on only moves the dock's memory`() {
        val dock = DockState()
        dock.accept(apps(NETFLIX, YOUTUBE, DISNEY))
        dock.onFocused(YOUTUBE)
        dock.hasFocus = false

        dock.accept(apps(NETFLIX, DISNEY))

        assertEquals(DISNEY, dock.rememberedKey)
        assertNull(dock.pendingFocus)
    }

    @Test
    fun `the last app gone hands memory to the All apps tile`() {
        val dock = DockState()
        dock.accept(apps(NETFLIX))
        dock.onFocused(NETFLIX)

        dock.accept(emptyList())

        assertEquals(DOCK_ALL_APPS_KEY, dock.rememberedKey)
        assertEquals(DOCK_ALL_APPS_KEY, dock.entryKey())
    }

    @Test
    fun `a refresh that keeps the focused tile never asks to move focus`() {
        val dock = DockState()
        dock.accept(apps(NETFLIX, YOUTUBE))
        dock.onFocused(YOUTUBE)
        dock.hasFocus = true

        dock.accept(apps(DISNEY, NETFLIX, YOUTUBE))

        assertEquals(YOUTUBE, dock.rememberedKey)
        assertNull(dock.pendingFocus)
    }

    @Test
    fun `focus enters the dock on the remembered tile, else on the first one`() {
        val dock = DockState()
        assertEquals(DOCK_ALL_APPS_KEY, dock.entryKey())

        dock.accept(apps(NETFLIX, YOUTUBE))
        assertEquals(NETFLIX, dock.entryKey())

        dock.onFocused(YOUTUBE)
        assertEquals(YOUTUBE, dock.entryKey())
    }

    @Test
    fun `an entry never aims at a tile the dock does not show`() {
        val dock = DockState()
        dock.accept(apps(NETFLIX, YOUTUBE))
        dock.onFocused("not.in.dock")

        assertEquals(NETFLIX, dock.entryKey())
    }

    @Test
    fun `the moved app uninstalled mid-move ends the move and hands focus on`() {
        val dock = DockState()
        dock.accept(apps(NETFLIX, YOUTUBE, DISNEY))
        dock.onFocused(NETFLIX)
        dock.hasFocus = true
        dock.startMove(NETFLIX)
        dock.step(1)

        dock.accept(apps(YOUTUBE, DISNEY))

        assertNull(dock.move)
        assertEquals(listOf(YOUTUBE, DISNEY, DOCK_ALL_APPS_KEY), dock.keys)
        assertEquals(DISNEY, dock.rememberedKey)
        assertEquals(DISNEY, dock.pendingFocus)
    }

    @Test
    fun `another app uninstalled mid-move leaves the move over what is still shown`() {
        val dock = DockState()
        dock.accept(apps(NETFLIX, YOUTUBE, DISNEY))
        dock.onFocused(NETFLIX)
        dock.hasFocus = true
        dock.startMove(NETFLIX)
        dock.step(1)

        dock.accept(apps(NETFLIX, DISNEY))

        assertEquals(listOf(NETFLIX, DISNEY), dock.move?.current)
        assertEquals(listOf(NETFLIX, DISNEY, DOCK_ALL_APPS_KEY), dock.keys)
        assertEquals(NETFLIX, dock.rememberedKey)
        assertNull(dock.pendingFocus)
    }

    @Test
    fun `move mode shows the edited order and ending it shows the dock again`() {
        val dock = DockState()
        dock.accept(apps(NETFLIX, YOUTUBE))
        dock.startMove(NETFLIX)
        dock.step(1)

        assertEquals(listOf(YOUTUBE, NETFLIX, DOCK_ALL_APPS_KEY), dock.keys)
        assertEquals(1, dock.endMove()?.position)
        assertEquals(listOf(NETFLIX, YOUTUBE, DOCK_ALL_APPS_KEY), dock.keys)
    }

    @Test
    fun `a move only starts on an app the dock shows`() {
        val dock = DockState()
        dock.accept(apps(NETFLIX))

        dock.startMove(YOUTUBE)

        assertNull(dock.move)
    }

    @Test
    fun `an OK held when the move ends does not complete on its release`() {
        val dock = DockState()
        dock.accept(apps(NETFLIX, YOUTUBE))
        dock.startMove(NETFLIX)
        dock.confirm.completes(ACTION_DOWN, 0)

        dock.endMove()

        assertFalse(dock.confirm.completes(ACTION_UP, 0))
    }

    private fun apps(vararg packages: String) = packages.map { TvApp(it, "$it.Main", it, 0L) }

    private companion object {
        const val NETFLIX = "com.netflix.ninja"
        const val YOUTUBE = "com.google.android.youtube.tv"
        const val DISNEY = "com.disney.disneyplus"
    }
}
