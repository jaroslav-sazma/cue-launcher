package app.cue.launcher.tv.continuewatching

import app.cue.launcher.tv.home.ContinueRowContent
import app.cue.launcher.tv.home.ContinueRowState
import app.cue.launcher.tv.home.RowFiltersTest.Companion.NETFLIX
import app.cue.launcher.tv.home.RowFiltersTest.Companion.continueItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CombinedContinueTest {

    @Test
    fun `both sources in one row, the last watched first, each read kept`() {
        val merged = mergedContinueState(
            ContinueState.Items(listOf(netflix("n1", 300), netflix("n2", 100)), read = setOf(ContinueOrigin.WatchNext)),
            youtube(youtubeCard("yt/aaaaaaaaaaa", 200)),
        )

        assertEquals(
            ContinueState.Items(
                listOf(netflix("n1", 300), youtubeCard("yt/aaaaaaaaaaa", 200), netflix("n2", 100)),
                read = setOf(ContinueOrigin.WatchNext, ContinueOrigin.YouTube),
            ),
            merged,
        )
    }

    @Test
    fun `the row waits for both sources`() {
        assertEquals(ContinueState.Loading, mergedContinueState(ContinueState.Loading, youtube()))
        val watchNext = ContinueState.Items(emptyList(), read = setOf(ContinueOrigin.WatchNext))
        assertEquals(ContinueState.Loading, mergedContinueState(watchNext, ContinueState.Loading))
    }

    @Test
    fun `Watch Next asking for its permission shows YouTube's titles with the request after them`() {
        val card = youtubeCard("yt/aaaaaaaaaaa", 200)

        assertEquals(
            ContinueState.Items(listOf(card), read = setOf(ContinueOrigin.YouTube), access = true),
            mergedContinueState(ContinueState.NeedsPermission, youtube(card)),
        )
        assertEquals(ContinueState.NeedsPermission, mergedContinueState(ContinueState.NeedsPermission, youtube()))
    }

    @Test
    fun `Watch Next failing while YouTube has titles prunes none of Watch Next's hidden titles`() {
        val notRead = ContinueState.Items(emptyList(), read = emptySet())
        val merged = mergedContinueState(notRead, youtube(youtubeCard("yt/aaaaaaaaaaa", 200))) as ContinueState.Items
        val hidden = mapOf("$NETFLIX/p:1" to 50L, "yt/bbbbbbbbbbb" to 10L, "yt/aaaaaaaaaaa" to 200L)

        assertEquals(listOf("yt/bbbbbbbbbbb"), staleHidden(merged.items, hidden, merged.read))
    }

    @Test
    fun `a source read empty prunes nothing of its own, another one read prunes its own`() {
        val hidden = mapOf("$NETFLIX/p:1" to 50L, "yt/bbbbbbbbbbb" to 10L)
        val both = setOf(ContinueOrigin.WatchNext, ContinueOrigin.YouTube)

        assertEquals(listOf("$NETFLIX/p:1"), staleHidden(listOf(netflix("n1", 1)), hidden, both))
        assertEquals(emptyList<String>(), staleHidden(emptyList(), hidden, both))
    }

    @Test
    fun `the request stands after the titles, and alone once they are all hidden`() {
        val row = ContinueRowState()
        val state = ContinueState.Items(
            listOf(youtubeCard("yt/aaaaaaaaaaa", 200)),
            read = setOf(ContinueOrigin.YouTube),
            access = true,
        )

        row.accept(state, permanentlyDenied = false)
        assertEquals(listOf("yt/aaaaaaaaaaa", ContinueRowContent.PERMISSION_KEY), row.cardKeys)

        row.accept(state, permanentlyDenied = true, hidden = mapOf("yt/aaaaaaaaaaa" to 200L))
        assertEquals(ContinueRowContent.Permission(permanentlyDenied = true), row.content)
    }

    private fun youtube(vararg cards: ContinueItem) =
        ContinueState.Items(cards.toList(), read = setOf(ContinueOrigin.YouTube))

    private fun netflix(key: String, engaged: Long) =
        continueItem("$NETFLIX/p:$key", NETFLIX).copy(lastEngagementMillis = engaged)

    private fun youtubeCard(key: String, engaged: Long) =
        continueItem(key, "com.google.android.youtube.tv").copy(lastEngagementMillis = engaged)
}
