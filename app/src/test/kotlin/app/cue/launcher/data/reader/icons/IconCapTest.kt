package app.cue.launcher.data.reader.icons

import app.cue.launcher.data.reader.FakeClock
import app.cue.launcher.data.reader.FakeServer
import app.cue.launcher.data.reader.Reply
import app.cue.launcher.data.reader.db.IconEntity
import app.cue.launcher.data.reader.net.ReaderCalls
import app.cue.launcher.data.reader.net.readerHttpClient
import app.cue.launcher.data.reader.page
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class IconCapTest {

    @Test
    fun `an icon over 512 kB is passed over for the next candidate, one of exactly 512 kB is kept`() = runBlocking {
        val server = FakeServer(
            mapOf(
                "https://www.site.example/" to page("page-feeds.html"),
                "https://www.site.example/apple-180.png" to Reply(body = ByteArray(CAP + 1), contentType = "image/png"),
                "https://www.site.example/apple-default.png" to Reply(body = ByteArray(CAP), contentType = "image/png"),
            ),
        )
        val store = Store("https://www.site.example/")
        val client = readerHttpClient("Cue/test", transport = server)
        val fetcher = IconFetcher(
            ReaderCalls { client },
            store,
            { bytes -> bytes },
            FakeClock(NOW),
            CoroutineScope(Dispatchers.Unconfined),
        )

        fetcher.refresh(IconOwner.Tab(1))

        val saved = store.saved.single()
        assertEquals("https://www.site.example/apple-default.png", saved.sourceUrl)
        assertEquals(CAP, saved.png?.size)
    }

    private class Store(private val page: String) : IconStore {

        val saved = ArrayList<IconEntity>()

        override suspend fun pageOf(owner: IconOwner): String = page

        override suspend fun iconOf(owner: IconOwner): IconEntity? = null

        override suspend fun save(owner: IconOwner, icon: IconEntity, page: String) {
            saved.add(icon)
        }

        override suspend fun retitle(owner: IconOwner, title: String?, page: String) = Unit
    }

    private companion object {

        const val CAP = 512 * 1024

        const val NOW = 10_000_000_000L
    }
}
