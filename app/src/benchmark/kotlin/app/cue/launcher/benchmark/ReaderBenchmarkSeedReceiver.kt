package app.cue.launcher.benchmark

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import app.cue.launcher.data.reader.db.FeedStatus
import app.cue.launcher.data.reader.db.IconEntity
import app.cue.launcher.data.reader.feed.FeedParse
import app.cue.launcher.data.reader.feed.FeedParser
import app.cue.launcher.data.reader.feed.XmlBytes
import app.cue.launcher.data.reader.icons.IconOwner
import app.cue.launcher.data.reader.icons.RoomIconStore
import app.cue.launcher.data.reader.net.FetchOutcome
import app.cue.launcher.feature.reader.ReaderGraphs
import app.cue.launcher.system.reader.PlatformIconDecoder
import app.cue.launcher.system.reader.PlatformXml
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrl

// BENCHMARK BUILDS ONLY, behind DUMP so only adb sends it; the release APK has neither this nor its
// manifest entry. For each source the seed's backup restored it writes the journey's made-up feed,
// read from the APK's assets with the reader's own parser, the way a load writes a fetched document,
// and the source's icon as fetched now: the attempt is now, so an opening within five minutes fetches
// no feed and no icon. Sent again, it adds nothing and only moves the attempt. The result is 1 once
// every source was written, 0 with the reason otherwise:
//   adb shell am broadcast -f 0x20 -n app.cue.launcher/app.cue.launcher.benchmark.ReaderBenchmarkSeedReceiver
class ReaderBenchmarkSeedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val seeded = runCatching { seed(app) }
                seeded.onFailure { Log.w(TAG, "Seeding the reader failed", it) }
                pending.resultCode = if (seeded.isSuccess) SEEDED else 0
                pending.resultData = seeded.getOrElse { it.message ?: it.toString() }
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun seed(app: Context): String {
        val graph = ReaderGraphs.of(app)
        val dao = graph.database.readerDao()
        val parser = FeedParser(PlatformXml.parsers, graph.sizes.imageSlots)
        val decoder = PlatformIconDecoder(graph.sizes.iconPx)
        val icons = RoomIconStore(dao)
        val now = graph.clock.now()
        return FEEDS.map { feed ->
            val source = checkNotNull(dao.feedByUrl(feed.url)) { "no source ${feed.url}: was the seed restored?" }
            val parse = app.assets.open(feed.document).use { parser.parse(XmlBytes.of(it), feed.url.toHttpUrl(), now) }
            val document = checkNotNull((parse as? FeedParse.Feed)?.feed?.takeIf { it.complete }) {
                "${feed.document} is not a whole feed"
            }
            graph.store.record(source.id, FetchOutcome.Fresh(document, null, null, null, null), now)
            val written = dao.feed(source.id)
            check(written?.status == FeedStatus.OK && written.lastAttemptAt == now) { "${feed.url} was not written" }
            val png = checkNotNull(decoder.toPng(app.assets.open(feed.icon).use { it.readBytes() })) { feed.icon }
            val owner = IconOwner.Feed(source.id)
            val icon = IconEntity(
                id = icons.iconOf(owner)?.id ?: 0,
                feedId = source.id,
                png = png,
                sourceUrl = feed.url,
                fetchedAt = now,
            )
            icons.save(owner, icon, icons.pageOf(owner) ?: feed.url)
            "${feed.document}: ${document.items.size} items"
        }.joinToString().also { Log.i(TAG, "Seeded $it") }
    }

    private class JourneyFeed(val url: String, val document: String, val icon: String)

    private companion object {

        const val TAG = "CueReaderSeed"

        const val SEEDED = 1

        // fixtures/baselineprofile/home.json restores these addresses, which no server answers.
        val FEEDS = listOf(
            JourneyFeed("https://feeds.example.org/articles.xml", "articles.xml", "icon-articles.png"),
            JourneyFeed("https://feeds.example.org/notes.xml", "notes.xml", "icon-notes.png"),
        )
    }
}
