package app.cue.launcher.feature.reader

import app.cue.launcher.data.reader.ReaderAddressProblem
import app.cue.launcher.data.reader.db.TabEntity
import app.cue.launcher.data.reader.feed.FeedFormat
import app.cue.launcher.data.reader.feed.ParsedFeed
import app.cue.launcher.data.reader.html.FeedLink
import app.cue.launcher.data.reader.icons.IconOwner
import app.cue.launcher.data.reader.load.AddResult
import app.cue.launcher.data.reader.net.FetchError
import app.cue.launcher.data.reader.net.FetchOutcome
import app.cue.launcher.data.reader.sources.SourceProbe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AddSourceFlowTest {

    private val feed = feed("https://a.example/feed")

    private val site = SourceProbe.Page(
        url = "https://a.example/",
        title = "A",
        feeds = listOf(FeedLink("https://a.example/feed", "All"), FeedLink("https://a.example/news", "News")),
    )

    private val probed = ArrayList<String>()

    private fun flow(answers: Map<String, SourceProbe>, add: AddResult = AddResult.Added(7)) = AddSourceFlow(
        probe = { input ->
            probed += input
            answers.getValue(input)
        },
        add = { add },
    )

    @Test
    fun `a feed shows its preview, and adding it ends the flow`() = runTest {
        val flow = flow(mapOf("a.example/feed" to feed))

        flow.submit("a.example/feed")
        assertEquals(AddStep.Preview(feed), flow.step.value)

        flow.confirm()
        assertEquals(AddStep.Added(7, "Feed"), flow.step.value)
    }

    @Test
    fun `a page with several feeds lists them, and a chosen one's back returns to the list`() = runTest {
        val news = feed("https://a.example/news")
        val flow = flow(mapOf("a.example" to site, "https://a.example/news" to news))

        flow.submit("a.example")
        val choose = AddStep.Choose(site)
        assertEquals(choose, flow.step.value)

        flow.choose(site.feeds[1])
        assertEquals(AddStep.Preview(news, choose), flow.step.value)

        flow.back()
        assertEquals(choose, flow.step.value)
        flow.back()
        assertEquals(AddStep.Edit(), flow.step.value)
    }

    @Test
    fun `a page with one feed goes straight to its preview, whose back goes to the address`() = runTest {
        val one = site.copy(feeds = site.feeds.take(1))
        val flow = flow(mapOf("a.example" to one, "https://a.example/feed" to feed))

        flow.submit("a.example")
        assertEquals(AddStep.Preview(feed), flow.step.value)
        assertEquals(listOf("a.example", "https://a.example/feed"), probed)

        flow.back()
        assertEquals(AddStep.Edit(), flow.step.value)
    }

    @Test
    fun `a page that lists no feed says so, and another address goes back to the field`() = runTest {
        val bare = site.copy(feeds = emptyList())
        val flow = flow(mapOf("a.example" to bare))

        flow.submit("a.example")

        assertEquals(AddStep.NoFeed(bare), flow.step.value)

        flow.back()
        assertEquals(AddStep.Edit(), flow.step.value)
    }

    @Test
    fun `the sheet's site takes only an icon stored for the same host, a source's before a tab's`() {
        val sources = listOf(
            SourceItem(1, SourceLabel("A news", "a.example")),
            SourceItem(2, SourceLabel("A blog", "a.example")),
            SourceItem(3, SourceLabel("B", "b.example")),
        )
        val tabs = TabBarUi.of(
            listOf(
                TabEntity(id = 8, url = "https://www.a.example/", position = 0),
                TabEntity(id = 9, url = "https://c.example/", position = 1),
            ),
            selected = null,
        ).tabs
        val stored = setOf(IconOwner.Feed(2), IconOwner.Tab(8), IconOwner.Tab(9))

        fun owner(host: String) = SheetIcons.ownerOf(SheetSite(host, null), sources, tabs, stored)

        assertEquals(IconOwner.Feed(2), owner("a.example"))
        assertEquals(IconOwner.Tab(9), owner("c.example"))
        assertEquals(null, owner("b.example"))
        assertEquals(null, owner("d.example"))
        assertEquals(null, owner("news.a.example"), "a subdomain is another site")
        assertEquals(SheetSite("a.example", null), SheetIcons.siteOf(AddStep.Preview(feed)))
        assertEquals(
            SheetSite("a.example", "https://a.example/blog"),
            SheetIcons.siteOf(AddStep.Preview(feed.copy(siteUrl = "https://a.example/blog"))),
        )
        assertEquals(
            SheetSite("a.example", "https://www.a.example/"),
            SheetIcons.siteOf(AddStep.NoFeed(site.copy(url = "https://www.a.example/"))),
        )
        assertEquals(null, SheetIcons.siteOf(AddStep.Edit()))
    }

    @Test
    fun `the sheet's site takes the icon of the same address before one of the same host`() {
        val sources = listOf(
            SourceItem(1, SourceLabel("News", "a.example"), "https://a.example/news/"),
            SourceItem(2, SourceLabel("Blog", "a.example"), "https://a.example/blog/"),
        )
        val tabs = TabBarUi.of(listOf(TabEntity(id = 8, url = "https://a.example/shop/", position = 0)), null).tabs
        val stored = setOf(IconOwner.Feed(1), IconOwner.Feed(2), IconOwner.Tab(8))

        fun owner(url: String?) = SheetIcons.ownerOf(SheetSite("a.example", url), sources, tabs, stored)

        assertEquals(IconOwner.Feed(2), owner("https://a.example/blog/"))
        assertEquals(IconOwner.Tab(8), owner("https://a.example/shop/"))
        assertEquals(IconOwner.Feed(1), owner("https://a.example/other/"), "an unknown address falls back to the host")
        assertEquals(IconOwner.Feed(1), owner(null))
    }

    @Test
    fun `Continue waits for an address, and spaces alone are none`() {
        assertFalse(AddSourceFlow.canSubmit(""))
        assertFalse(AddSourceFlow.canSubmit("   "))
        assertTrue(AddSourceFlow.canSubmit("a.example"))
        assertTrue(AddSourceFlow.canSubmit(" a.example "))
    }

    @Test
    fun `problems stay on the field, and a chosen feed's failure stays on the list`() = runTest {
        val flow = flow(
            mapOf(
                "ftp://x" to SourceProbe.Invalid(ReaderAddressProblem.SCHEME),
                "a.example/known" to SourceProbe.Known(3),
                "down.example" to SourceProbe.Failed(FetchError.HTTP, 403),
                "a.example" to site,
                "https://a.example/feed" to SourceProbe.Failed(FetchError.NOT_A_FEED),
            ),
        )

        flow.submit("ftp://x")
        assertEquals(AddStep.Edit(AddNotice.Problem(ReaderAddressProblem.SCHEME)), flow.step.value)
        flow.submit("a.example/known")
        assertEquals(AddStep.Edit(AddNotice.Known), flow.step.value)
        flow.submit("down.example")
        assertEquals(AddStep.Edit(AddNotice.Error(FetchError.HTTP, 403)), flow.step.value)

        flow.submit("a.example")
        flow.choose(site.feeds[0])
        assertEquals(AddStep.Choose(site, AddNotice.Error(FetchError.NOT_A_FEED, null)), flow.step.value)
    }

    @Test
    fun `a full list or a source added meanwhile goes back to the field with the reason`() = runTest {
        val full = flow(mapOf("a" to feed), add = AddResult.Full)
        full.submit("a")
        full.confirm()
        assertEquals(AddStep.Edit(AddNotice.Full), full.step.value)

        val known = flow(mapOf("a" to feed), add = AddResult.Known(2))
        known.submit("a")
        known.confirm()
        assertEquals(AddStep.Edit(AddNotice.Known), known.step.value)
    }

    @Test
    fun `a look the screen's stop cancels leaves the sheet where it was`() = runTest {
        val answer = CompletableDeferred<SourceProbe>()
        val flow = AddSourceFlow(probe = { answer.await() }, add = { AddResult.Added(1) })

        val look = launch { flow.submit("slow.example") }
        runCurrent()
        assertTrue(flow.step.value is AddStep.Looking)

        look.cancel()
        runCurrent()
        assertEquals(AddStep.Edit(), flow.step.value)
    }

    @Test
    fun `a stop during the second fetch, of a page's only feed, leaves the field editable`() = runTest {
        val one = site.copy(feeds = site.feeds.take(1))
        val never = CompletableDeferred<SourceProbe>()
        val flow = AddSourceFlow(
            probe = { input -> if (input == "a.example") one else never.await() },
            add = { AddResult.Added(1) },
        )

        val look = launch { flow.submit("a.example") }
        runCurrent()
        assertTrue(flow.step.value is AddStep.Looking)

        look.cancel()
        runCurrent()
        assertEquals(AddStep.Edit(), flow.step.value)
    }

    @Test
    fun `a stop during a chosen feed's fetch goes back to the list`() = runTest {
        val never = CompletableDeferred<SourceProbe>()
        val flow = AddSourceFlow(
            probe = { input -> if (input == "a.example") site else never.await() },
            add = { AddResult.Added(1) },
        )
        flow.submit("a.example")

        val look = launch { flow.choose(site.feeds[1]) }
        runCurrent()
        look.cancel()
        runCurrent()

        assertEquals(AddStep.Choose(site), flow.step.value)
    }

    private fun feed(url: String) = SourceProbe.Feed(
        url = url,
        title = "Feed",
        latestTitles = listOf("One", "Two", "Three"),
        siteUrl = null,
        fetched = FetchOutcome.Fresh(
            ParsedFeed(FeedFormat.RSS, "Feed", null, emptyList(), emptySet(), complete = true),
            etag = null,
            lastModified = null,
            fingerprint = null,
            movedTo = null,
        ),
    )
}
