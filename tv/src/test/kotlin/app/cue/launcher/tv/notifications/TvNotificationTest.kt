package app.cue.launcher.tv.notifications

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TvNotificationTest {

    @Test
    fun `the list shows the newest first`() {
        val shown = shownNotifications(listOf(posted("old", at = 1), posted("new", at = 3), posted("middle", at = 2)))

        assertEquals(listOf("new", "middle", "old"), shown.map { it.key })
    }

    @Test
    fun `a group summary and a notification without any text are left out`() {
        val shown = shownNotifications(
            listOf(
                posted("child"),
                posted("summary").copy(groupSummary = true),
                posted("blank", title = null, text = " "),
                posted("text only", title = null, text = "Only a text"),
            ),
        )

        assertEquals(setOf("child", "text only"), shown.map { it.key }.toSet())
    }

    @Test
    fun `what the user cannot clear is not listed`() {
        val shown = shownNotifications(
            listOf(posted("news"), posted("playing", ongoing = true), posted("state").copy(clearable = false)),
        )

        assertEquals(listOf("news"), shown.map { it.key })
    }

    @Test
    fun `the badge counts every listed notification and an empty list lights none`() {
        val items = listOf(posted("a"), posted("b"))

        assertEquals(NotificationBadge(2), NotificationShade(granted = true, items = items).badge)
        assertNull(NotificationShade(granted = true, items = emptyList()).badge)
    }

    @Test
    fun `without access the bell carries no badge`() {
        assertNull(NotificationShade(granted = false, items = listOf(posted("a"))).badge)
    }

    @Test
    fun `the badge shows up to nine and caps anything above`() {
        val nine = NotificationBadge(9)
        val ten = NotificationBadge(10)
        val many = NotificationBadge(42)

        assertEquals(9, nine.shown)
        assertFalse(nine.more)
        assertEquals(9, ten.shown)
        assertTrue(ten.more)
        assertEquals(9, many.shown)
        assertTrue(many.more)
    }

    @Test
    fun `clearing all takes every listed key`() {
        val shade = NotificationShade(granted = true, items = listOf(posted("a"), posted("b")))

        assertEquals(listOf("a", "b"), shade.clearableKeys)
    }

    @Test
    fun `a row reads the title over the text, or the text alone`() {
        val both = posted("both", title = "Doorbell", text = "Someone is at the door")
        val textOnly = posted("text", title = null, text = "Someone is at the door")

        assertEquals("Doorbell", both.headline)
        assertEquals("Someone is at the door", both.detail)
        assertEquals("Someone is at the door", textOnly.headline)
        assertNull(textOnly.detail)
    }

    companion object {
        fun posted(
            key: String,
            at: Long = 0,
            title: String? = "Title $key",
            text: String? = "Text $key",
            ongoing: Boolean = false,
        ) = TvNotification(
            key = key,
            packageName = "com.example",
            title = title,
            text = text,
            postTime = at,
            ongoing = ongoing,
            clearable = !ongoing,
        )
    }
}
