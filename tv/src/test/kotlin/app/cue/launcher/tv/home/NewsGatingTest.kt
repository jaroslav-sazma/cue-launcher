package app.cue.launcher.tv.home

import app.cue.launcher.tv.settings.Stored
import app.cue.launcher.tv.settings.stored
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class NewsGatingTest {

    @Test
    fun `the feed waits for the stored genre`() {
        assertNull(newsInputOf(emptyList(), Stored.Unread, kid = false, hidden = emptyList()))
    }

    @Test
    fun `a read genre, even the default, reaches the feed`() {
        assertEquals(
            NewsInput(storedGenre = null),
            newsInputOf(emptyList(), Stored.Read(null), kid = false, hidden = emptyList()),
        )
        assertEquals(
            NewsInput(storedGenre = "comedy", kid = true, hidden = setOf("a")),
            newsInputOf(emptyList(), Stored.Read("comedy"), kid = true, hidden = listOf("a")),
        )
    }

    @Test
    fun `a stored flow marks its values as read`() = runTest {
        assertEquals(Stored.Read(null), flowOf<String?>(null).stored().first())
    }
}
