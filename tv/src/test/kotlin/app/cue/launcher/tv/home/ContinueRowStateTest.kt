package app.cue.launcher.tv.home

import app.cue.launcher.tv.continuewatching.ContinueItem
import app.cue.launcher.tv.continuewatching.ContinueState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ContinueRowStateTest {

    @Test
    fun `a refresh keeps the remembered card and never asks to move focus`() {
        val row = ContinueRowState()
        row.accept(items("a", "b", "c"), permanentlyDenied = false)
        row.onFocused("b")
        row.hasFocus = true

        row.accept(items("new", "a", "b", "c"), permanentlyDenied = false)

        assertEquals("b", row.rememberedKey)
        assertNull(row.pendingFocus)
    }

    @Test
    fun `a focused card that vanished hands focus to its neighbour`() {
        val row = ContinueRowState()
        row.accept(items("a", "b", "c"), permanentlyDenied = false)
        row.onFocused("b")
        row.hasFocus = true

        row.accept(items("a", "c"), permanentlyDenied = false)

        assertEquals("c", row.rememberedKey)
        assertEquals(PendingFocus.Card("c"), row.pendingFocus)
    }

    @Test
    fun `a vanished card the focus is not on only moves the row's memory`() {
        val row = ContinueRowState()
        row.accept(items("a", "b", "c"), permanentlyDenied = false)
        row.onFocused("b")
        row.hasFocus = false

        row.accept(items("a", "c"), permanentlyDenied = false)

        assertEquals("c", row.rememberedKey)
        assertNull(row.pendingFocus)
    }

    @Test
    fun `granting access moves focus from the access card to the first title`() {
        val row = ContinueRowState()
        row.accept(ContinueState.NeedsPermission, permanentlyDenied = false)
        row.onFocused(ContinueRowContent.PERMISSION_KEY)
        row.hasFocus = true

        row.accept(items("a", "b"), permanentlyDenied = false)

        assertEquals(PendingFocus.Card("a"), row.pendingFocus)
    }

    @Test
    fun `a denial keeps the access card and the focus on it`() {
        val row = ContinueRowState()
        row.accept(ContinueState.NeedsPermission, permanentlyDenied = false)
        row.onFocused(ContinueRowContent.PERMISSION_KEY)
        row.hasFocus = true

        row.accept(ContinueState.NeedsPermission, permanentlyDenied = true)

        assertEquals(ContinueRowContent.Permission(permanentlyDenied = true), row.content)
        assertEquals(ContinueRowContent.PERMISSION_KEY, row.rememberedKey)
        assertNull(row.pendingFocus)
    }

    @Test
    fun `a focused row that empties hands focus to the header`() {
        val row = ContinueRowState()
        row.accept(items("a"), permanentlyDenied = false)
        row.onFocused("a")
        row.hasFocus = true

        row.accept(items(), permanentlyDenied = false)

        assertNull(row.rememberedKey)
        assertEquals(PendingFocus.Away, row.pendingFocus)
    }

    // The emptied row leaves composition without reporting the focus it lost, so hasFocus is never
    // cleared from outside; refilling it must not pull focus back from the header (03 §7).
    @Test
    fun `a row that grows from empty while its focus flag was stale does not take focus`() {
        val row = ContinueRowState()
        row.accept(items("a"), permanentlyDenied = false)
        row.onFocused("a")
        row.hasFocus = true
        row.accept(items(), permanentlyDenied = false)
        row.onPendingFocusHandled()

        row.accept(items("b"), permanentlyDenied = false)

        assertEquals("b", row.rememberedKey)
        assertNull(row.pendingFocus)
        assertFalse(row.hasFocus)
    }

    @Test
    fun `a focused card that vanishes as another arrives hands focus to what stands at its index`() {
        val row = ContinueRowState()
        row.accept(items("a", "b", "c"), permanentlyDenied = false)
        row.onFocused("b")
        row.hasFocus = true

        row.accept(items("new", "a", "c"), permanentlyDenied = false)

        assertEquals("a", row.rememberedKey)
        assertEquals(PendingFocus.Card("a"), row.pendingFocus)
        assertTrue(row.hasFocus)
    }

    // Off the JVM the list has no layout, so every previous card counts as disposed — exactly the
    // branch the step by index is for.
    @Test
    fun `a step back from a mid-row card scrolls it in and sends focus after it`() {
        val row = ContinueRowState()
        row.accept(items("a", "b", "c"), permanentlyDenied = false)
        row.onFocused("b")

        assertTrue(row.stepToPrevious())
        assertEquals(PendingFocus.Card("a"), row.pendingFocus)
    }

    @Test
    fun `a step back stops on the first card, the filter card and an unremembered row`() {
        val row = ContinueRowState()
        row.accept(items("a", "b"), permanentlyDenied = false)

        assertFalse(row.stepToPrevious())

        row.onFocused("a")
        assertFalse(row.stepToPrevious())

        row.onFilterFocused()
        assertFalse(row.stepToPrevious())
    }

    private fun items(vararg keys: String) = ContinueState.Items(
        keys.map { key ->
            ContinueItem(
                key = key,
                packageName = "p",
                serviceLabel = null,
                title = key,
                seasonNumber = null,
                episodeNumber = null,
                imageUri = null,
                intentUri = null,
                positionMillis = null,
                durationMillis = null,
                lastEngagementMillis = 0,
            )
        },
    )
}
