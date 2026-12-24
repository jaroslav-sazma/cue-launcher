package app.cue.launcher.feature.reader

import app.cue.launcher.data.reader.ReaderAddressProblem
import app.cue.launcher.data.reader.db.TabEntity
import app.cue.launcher.data.reader.tabs.TabEdit
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

// Only a new address makes TabsController forget the tab's WebView, renew its icon and judge its
// website's data; a new name alone touches none of them.
class EditLeftoversTest {

    private val before = TabEntity(id = 3, url = "https://news.example.net/", title = "Example News", position = 1)

    private val other = TabEntity(id = 5, url = "https://www.reviews.example/", position = 0)

    @Test
    fun `a new address leaves the old page, its address and the other tabs' addresses`() {
        val after = before.copy(url = "https://news.example.net/news", title = null, name = "News")
        val left = EditLeftovers.of(3, TabEdit.Edited(before, after, listOf(other, after)))

        assertEquals(
            EditLeftovers(
                page = WebTarget(3, "https://news.example.net/"),
                address = "https://news.example.net/news",
                others = listOf("https://www.reviews.example/"),
            ),
            left,
        )
    }

    @Test
    fun `a new name alone leaves nothing`() {
        val after = before.copy(name = "News")
        assertNull(EditLeftovers.of(3, TabEdit.Edited(before, after, listOf(other, after))))
    }

    @Test
    fun `an edit that changed nothing leaves nothing`() {
        listOf(
            TabEdit.Unchanged,
            TabEdit.Known,
            TabEdit.Missing,
            TabEdit.Invalid(ReaderAddressProblem.HOST),
            null,
        ).forEach { assertNull(EditLeftovers.of(3, it)) }
    }
}
