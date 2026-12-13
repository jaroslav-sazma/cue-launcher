package app.cue.launcher.watch.datalayer

import app.cue.launcher.wearcontract.WearPaths
import com.google.android.gms.wearable.DataEvent
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class ContentChangeTest {

    private class FakeStore(var stored: ByteArray? = null) {
        val calls = mutableListOf<String>()
        var redraws = 0

        suspend fun apply(changes: List<ContentChange>) = applyContentChanges(
            changes = changes,
            store = { bytes ->
                calls += "store"
                stored = bytes
                true
            },
            clear = {
                calls += "clear"
                (stored != null).also { stored = null }
            },
            redraw = { redraws++ },
        )
    }

    @Test
    fun `the phone deleting the content is a deletion, whatever the item held`() {
        assertSame(ContentChange.Deleted, contentChangeOf(DataEvent.TYPE_DELETED, WearPaths.CONTENT) { null })
    }

    @Test
    fun `another path, or a change without data, is no content change`() {
        assertNull(contentChangeOf(DataEvent.TYPE_DELETED, "/other") { null })
        assertNull(contentChangeOf(DataEvent.TYPE_CHANGED, WearPaths.CONTENT) { null })
    }

    @Test
    fun `a deletion clears the stored content and redraws the widget`() = runBlocking {
        val store = FakeStore(stored = byteArrayOf(1))

        store.apply(listOf(ContentChange.Deleted))

        assertNull(store.stored)
        assertEquals(listOf("clear"), store.calls)
        assertEquals(1, store.redraws)
    }

    @Test
    fun `a deletion with nothing stored leaves the widget as it is`() = runBlocking {
        val store = FakeStore()

        store.apply(listOf(ContentChange.Deleted))

        assertEquals(listOf("clear"), store.calls)
        assertEquals(0, store.redraws)
    }

    @Test
    fun `a put after a deletion in the same batch is stored, with one redraw`() = runBlocking {
        val store = FakeStore(stored = byteArrayOf(1))
        val put = checkNotNull(contentChangeOf(DataEvent.TYPE_CHANGED, WearPaths.CONTENT) { byteArrayOf(2) })

        store.apply(listOf(ContentChange.Deleted, put))

        assertEquals(listOf("clear", "store"), store.calls)
        assertEquals(2.toByte(), store.stored?.single())
        assertEquals(1, store.redraws)
    }
}
