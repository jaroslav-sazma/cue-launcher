package app.cue.launcher.tv.continuewatching

import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class YoutubeStateTest {

    @Test
    fun `a switch found off reads nothing, and first deletes what an unfinished switch-off left`() = runTest {
        var cleared = 0

        val states = youtubeStateOf(flowOf(false), titles = { error("read while off") }) { cleared++ }.toList()

        assertEquals(listOf(ContinueState.Items(emptyList(), read = emptySet())), states)
        assertEquals(1, cleared)
    }

    @Test
    fun `a switch on reads the titles and deletes nothing`() = runTest {
        var cleared = 0
        val read = ContinueState.Items(emptyList(), read = setOf(ContinueOrigin.YouTube))

        val states = youtubeStateOf(flowOf(true), titles = { flowOf(read) }) { cleared++ }.toList()

        assertEquals(listOf(read), states)
        assertEquals(0, cleared)
    }
}
