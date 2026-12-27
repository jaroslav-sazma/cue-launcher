package app.cue.launcher.debug.reader

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import android.util.Xml
import androidx.room.withTransaction
import app.cue.launcher.data.reader.ReaderFiles
import app.cue.launcher.data.reader.ReaderTabConfig
import app.cue.launcher.data.reader.backup.ReaderTransfer
import app.cue.launcher.data.reader.db.ReaderSql
import app.cue.launcher.data.reader.feed.FeedImages.BIG_MIN_WIDTH
import app.cue.launcher.data.reader.feed.FeedParse
import app.cue.launcher.data.reader.feed.FeedParser
import app.cue.launcher.data.reader.feed.ImageSlots
import app.cue.launcher.data.reader.feed.XmlBytes
import app.cue.launcher.data.reader.feed.readerSettings
import app.cue.launcher.data.reader.icons.IconOwner
import app.cue.launcher.data.reader.load.AddResult
import app.cue.launcher.data.reader.load.NewSource
import app.cue.launcher.data.reader.net.FeedRequest
import app.cue.launcher.data.reader.sources.SourceProbe
import app.cue.launcher.feature.reader.ArticleLayout
import app.cue.launcher.feature.reader.CardKind
import app.cue.launcher.feature.reader.ReaderGraphs
import app.cue.launcher.system.reader.PlatformReaderLog
import app.cue.launcher.system.reader.PlatformXml
import app.cue.launcher.system.reader.ReaderBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.File
import java.io.IOException
import java.io.StringReader
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

// Debug builds only, in the reader's process: checks on the phone what the JVM tests cannot, with the
// platform's own XML parser and SQLite and the emulator's real network.
//   adb shell am broadcast -n app.cue.launcher.debug/app.cue.launcher.debug.reader.ReaderProbeReceiver \
//       --es probe parser|plans|smoke|sources|add|remove|icons|clear|tabs|tabs-add|tabs-clear|bridge-tabs|db-hold|webdata|webview|webview-warm|renderer|cookies|load-watch|undo-mark|forget-newest|pictures|big-flags \
//       [--es urls https://a.example/feed,https://b.example/rss] [--ez keep true] [--el millis 8000]
// Results go to logcat under CueReader. The smoke removes the sources it added when it is done,
// unless it is told to keep them; sources lists what is stored, add stores the addresses as sources
// without fetching them (any address, a slow one included), remove removes the sources stored under
// the given addresses and no other, icons lists the sources whose icon was
// asked for and clear removes every source. tabs lists the website tabs, tabs-add adds the given
// addresses as tabs and tabs-clear removes them; bridge-tabs replaces the tabs with the given ones
// through the backup's bridge, as a restore would, the sources kept; db-hold holds reader.db's
// write transaction for the given millis, so a restore's replacing that has taken its file answers
// after the launcher stopped waiting; webdata gives the sizes of the WebView's data and cache;
// webview times the first WebView of a fresh process and webview-warm the same after
// WebViewCompat.startUpWebView, both with the features and the HTTP cache's default quota; renderer
// ends the renderer of the open tab, as a crash would; cookies lists the cookie store's cookies for
// the given addresses; load-watch follows the loads for the given millis and logs each one's time and
// counts, how often the article list was redrawn meanwhile and how many sources keep validators;
// undo-mark makes the newest read stamp unread again, as Undo would; forget-newest drops the given
// sources' newest articles (the millis extra is their count) with their keys and validators, so the
// next pull brings them back as new; pictures counts per source the unread articles with a picture,
// a declared big one, a measured size and the flag a load set, the sizes waiting for the next load,
// and the big cards the unread list shows for all sources and for each; big-flags turns every big
// card off, or with keep back on as the stored sizes have it, to compare the list with and without.
class ReaderProbeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val probe = intent.getStringExtra("probe")
        val urls = intent.getStringExtra("urls")?.split(',')?.map(String::trim)?.filter(String::isNotEmpty).orEmpty()
        val keep = intent.getBooleanExtra("keep", false)
        val millis = intent.getLongExtra("millis", DB_HOLD_MILLIS)
        // WebView wants the main thread, where onReceive already is.
        val web = ReaderWebProbe(context) { message ->
            log(message)
            log("probe $probe done")
            pending.finish()
        }
        when (probe) {
            "webview" -> return web.cold()
            "webview-warm" -> return web.warm()
            "renderer" -> return web.terminate()
            "cookies" -> return web.cookies(urls)
            // Past a broadcast's time limit, so the receiver is done at once and the watch runs on.
            "load-watch" -> {
                CoroutineScope(SupervisorJob() + Dispatchers.Default).launch { loadWatch(context, millis) }
                pending.finish()
                return
            }
        }
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                when (probe) {
                    "parser" -> parser()
                    "plans" -> plans(context)
                    "smoke" -> smoke(context, urls, keep)
                    "sources" -> sources(context)
                    "add" -> add(context, urls)
                    "remove" -> remove(context, urls)
                    "clear" -> clear(context)
                    "icons" -> icons(context)
                    "tabs" -> tabs(context)
                    "tabs-clear" -> clearTabs(context)
                    "bridge-tabs" -> bridgeTabs(context, urls)
                    "db-hold" -> ReaderGraphs.of(context).database.withTransaction { delay(millis) }
                    "tabs-add" -> urls.forEach { log("tab $it -> ${ReaderGraphs.of(context).tabs.add(it)}") }
                    "webdata" -> webData(context)
                    "undo-mark" -> undoLatestMark(context)
                    "forget-newest" -> forgetNewest(context, urls, millis.toInt())
                    "pictures" -> pictures(context)
                    "big-flags" -> bigFlags(context, keep)
                    else -> log("unknown probe $probe")
                }
            } finally {
                log("probe $probe done")
                pending.finish()
            }
        }
    }

    // The newest read stamp is the last batch, a mark of a day or of all, or the last article marked;
    // like Undo it brings them back from the archive too. Inside Room's own transaction, so the open
    // list hears of it.
    private suspend fun undoLatestMark(context: Context) {
        val database = ReaderGraphs.of(context).database
        val unread = database.withTransaction {
            val db = database.openHelper.writableDatabase
            db.execSQL(
                "UPDATE article SET readAt = NULL, sweptAt = NULL WHERE readAt = (SELECT MAX(readAt) FROM article)",
            )
            db.query("SELECT COUNT(*) FROM article WHERE readAt IS NULL").use { cursor ->
                cursor.moveToFirst()
                cursor.getInt(0)
            }
        }
        log("undo-mark: $unread unread")
    }

    // The source's newest articles and their keys go, and its validators, so the next pull brings them
    // back as new: the "N new" pill's way in on a feed that has nothing new.
    private suspend fun forgetNewest(context: Context, urls: List<String>, count: Int) {
        val database = ReaderGraphs.of(context).database
        database.withTransaction { forget(database.openHelper.writableDatabase, urls, count) }
    }

    private fun forget(db: androidx.sqlite.db.SupportSQLiteDatabase, urls: List<String>, count: Int) {
        urls.forEach { url ->
            val feed = "(SELECT id FROM feed WHERE url = '${url.replace("'", "''")}')"
            val newest = "SELECT a.id FROM article a JOIN entry e ON e.articleId = a.id WHERE e.feedId = $feed " +
                "ORDER BY a.publishedAt DESC LIMIT $count"
            db.execSQL("DELETE FROM entry WHERE articleId IN ($newest)")
            db.execSQL("DELETE FROM article WHERE id NOT IN (SELECT articleId FROM entry WHERE articleId IS NOT NULL)")
            db.execSQL(
                "UPDATE feed SET etag = NULL, lastModified = NULL, fingerprint = NULL, lastAttemptAt = NULL " +
                    "WHERE id = $feed",
            )
            log("forget-newest $url: $count")
        }
    }

    private fun parser() {
        val raw = Xml.newPullParser()
        log("defaults: docdecl=${raw.getFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL)} " +
            "namespaces=${raw.getFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES)} class=${raw.javaClass.name}")
        val set = Xml.newPullParser().readerSettings()
        log("reader settings: docdecl=${set.getFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL)} " +
            "relaxed=${set.getFeature("http://xmlpull.org/v1/doc/features.html#relaxed")}")
        log("1 nbsp raw text: ${rawText("<t>a&nbsp;b</t>")}")
        log("1 nbsp title: ${titles(rss("<item><guid>1</guid><title>a&nbsp;b</title></item>"))}")
        log("2 undeclared prefix raw text: ${rawText("<t><media:x>inside</media:x></t>")}")
        val thumbnail = "<media:thumbnail url=\"https://img.example/t.jpg\" width=\"300\"/>"
        log("2 undeclared prefix item: " + feed(rss("<item><guid>2</guid><title>T</title>$thumbnail</item>")))
        val spaced = "\n\n   <?xml version=\"1.0\"?><rss version=\"2.0\"><channel><title>x</title></channel></rss>"
        log("3 whitespace before <?xml, raw parser: ${rawText(spaced)}")
        log("3 whitespace before <?xml, reader: ${feed(spaced)}")
        log("4 invalid character reference: ${feed(rss(INVALID_REFERENCE))}")
        log("5 nested entities: ${feed(ENTITIES)}")
        log("6 cut short: ${feed(TRUNCATED)}")
        log("7 windows-1250 declaration: ${feed(CZECH, "windows-1250")}")
        log("8 a PHP warning after </rss>: ${feed(rss(ONE_ITEM) + PHP_WARNING)}")
        log("9 a <script> after </rss>: ${feed(rss(ONE_ITEM) + SCRIPT)}")
        log("10 a BOM after </rss>: ${feed(rss(ONE_ITEM) + BOM)}")
        log("11 comments and whitespace after </rss>: ${feed(rss(ONE_ITEM) + COMMENTS)}")
        log("12 cut after a whole item: ${feed(CUT_AFTER_ITEM)}")
        log("13 the root closed by a stray end tag: ${feed(STRAY_END)}")
        tokenCap()
    }

    // 100 000 xmlns attributes take the platform parser seconds; the reader's input gives up first.
    private fun tokenCap() {
        val attributes = (0 until ATTRIBUTES).joinToString(" ") { "xmlns:a$it=\"https://n.example/$it\"" }
        val root = "<rss version=\"2.0\" $attributes><channel><title>T</title></channel></rss>"
        val inItem = rss("$ONE_ITEM<item $attributes><guid>late</guid><title>Late</title></item>")
        listOf("14 token cap on the root" to root, "15 token cap on an item" to inItem).forEach { (name, document) ->
            val started = System.nanoTime()
            val result = feed(document)
            log("$name (${document.length} chars): $result in ${(System.nanoTime() - started) / NANOS_PER_MILLI} ms")
        }
    }

    private fun rawText(document: String): String = try {
        val parser = Xml.newPullParser().readerSettings()
        parser.setInput(StringReader(document))
        val texts = ArrayList<String>()
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.TEXT) texts.add(parser.text)
            if (parser.eventType == XmlPullParser.START_TAG) {
                texts.add("<${parser.prefix.orEmpty()}:${parser.name} ns=${parser.namespace}>")
            }
        }
        "ok $texts"
    } catch (e: XmlPullParserException) {
        "threw ${e.message}"
    }

    private fun titles(document: String): String = feed(document)

    private fun feed(document: String, charset: String = "UTF-8"): String = try {
        val parser = FeedParser(PlatformXml.parsers, ImageSlots(IMAGE_SLOT, BIG_IMAGE_SLOT))
        val bytes = XmlBytes.of(document.toByteArray(charset(charset)).inputStream())
        when (val parse = parser.parse(bytes, "https://probe.example/feed".toHttpUrl(), System.currentTimeMillis())) {
            is FeedParse.NotAFeed -> "not a feed: ${parse.root}"
            is FeedParse.Feed -> "complete=${parse.feed.complete} title=${parse.feed.title} " +
                parse.feed.items.map { "[${it.key}|${it.title}|${it.imageUrl}]" }
        }
    } catch (e: IOException) {
        "threw $e"
    }

    private fun plans(context: Context) {
        val db = ReaderGraphs.of(context).database.openHelper.readableDatabase
        db.query("SELECT sqlite_version()").use { if (it.moveToFirst()) log("sqlite ${it.getString(0)}") }
        listOf(
            ReaderSql.UNREAD_KEYS_OLDEST to "NULL",
            ReaderSql.UNREAD_KEYS_NEWEST to "7",
            ReaderSql.UNREAD_FIRST_OLDEST to "7",
            ReaderSql.UNREAD_COUNTS to "NULL",
        ).forEach { (sql, feedId) ->
            val text = sql.replace(":feedId", feedId).replace(":limit", "20")
            db.query("EXPLAIN QUERY PLAN $text").use { rows ->
                val lines = ArrayList<String>()
                while (rows.moveToNext()) lines.add(rows.getString(rows.getColumnIndexOrThrow("detail")))
                log("plan [feedId=$feedId] ${text.take(PLAN_PREFIX)}…\n  ${lines.joinToString("\n  ")}")
            }
        }
    }

    private suspend fun sources(context: Context) {
        val dao = ReaderGraphs.of(context).database.readerDao()
        dao.feeds().forEach { feed ->
            log("source ${feed.id} ${feed.url} ${feed.status} lastAttemptAt=${feed.lastAttemptAt} error=${feed.error}")
        }
        log("unread articles stored: ${dao.unreadFirstOldest(null, Long.MAX_VALUE, LIMIT).size}")
    }

    private suspend fun pictures(context: Context) {
        val graph = ReaderGraphs.of(context)
        val db = graph.database.openHelper.readableDatabase
        db.query(
            "SELECT e.feedId, COUNT(DISTINCT a.id), COUNT(DISTINCT CASE WHEN a.imageUrl IS NOT NULL THEN a.id END), " +
                "COUNT(DISTINCT CASE WHEN a.bigImageUrl IS NOT NULL THEN a.id END), " +
                "COUNT(DISTINCT CASE WHEN a.imageWidth IS NOT NULL THEN a.id END), " +
                "COUNT(DISTINCT CASE WHEN a.imageWidth >= $BIG_MIN_WIDTH THEN a.id END), " +
                "COUNT(DISTINCT CASE WHEN a.bigImage THEN a.id END), " +
                "GROUP_CONCAT(DISTINCT a.imageWidth) FROM article a JOIN entry e ON e.articleId = a.id " +
                "WHERE a.sweptAt IS NULL GROUP BY e.feedId",
        ).use { c ->
            while (c.moveToNext()) {
                log(
                    "pictures feed=${c.getLong(0)} articles=${c.getInt(1)} image=${c.getInt(2)} declared=${c.getInt(3)} " +
                        "measured=${c.getInt(4)} measuredBig=${c.getInt(5)} flag=${c.getInt(6)} widths=${c.getString(7)}",
                )
            }
        }
        db.query("SELECT COUNT(*), COUNT(CASE WHEN width >= $BIG_MIN_WIDTH THEN 1 END) FROM image_size").use { c ->
            c.moveToFirst()
            log("pictures waiting for the next load: ${c.getInt(0)}, big ${c.getInt(1)}")
        }
        val dao = graph.database.readerDao()
        val now = graph.clock.now()
        (listOf<Long?>(null) + dao.feeds().map { it.id }).forEach { feedId ->
            val keys = dao.unreadOldest(feedId, Long.MAX_VALUE).first()
            val layout = ArticleLayout.of(keys, now, graph.clock.zone(), archive = false)
            val big = keys.indices.count { layout.kindOf(it) == CardKind.BIG }
            log("big cards feed=${feedId ?: "all"} days=${layout.days.size} big=$big")
        }
    }

    // Inside Room's transaction, so the open list hears of it.
    private suspend fun bigFlags(context: Context, on: Boolean) {
        val database = ReaderGraphs.of(context).database
        database.withTransaction {
            database.openHelper.writableDatabase.execSQL(
                if (on) {
                    "UPDATE article SET bigImage = bigImageUrl IS NOT NULL OR IFNULL(imageWidth, 0) >= $BIG_MIN_WIDTH"
                } else {
                    "UPDATE article SET bigImage = 0"
                },
            )
        }
        log("big flags ${if (on) "as measured" else "off"}")
    }

    private suspend fun add(context: Context, urls: List<String>) {
        val store = ReaderGraphs.of(context).store
        urls.forEach { url -> log("add $url -> ${store.add(NewSource(url, null, null), System.currentTimeMillis())}") }
    }

    private suspend fun remove(context: Context, urls: List<String>) {
        val graph = ReaderGraphs.of(context)
        val gone = graph.database.readerDao().feeds().filter { it.url in urls }
        gone.forEach { graph.repository.remove(it.id) }
        log("removed ${gone.size} sources: ${gone.joinToString { it.url }}")
    }

    // Which sources' icons were asked for so far: an icon row exists once a fetch ended either way.
    private suspend fun icons(context: Context) {
        val dao = ReaderGraphs.of(context).database.readerDao()
        val asked = dao.feeds().mapNotNull { feed ->
            dao.iconOfFeed(feed.id)?.let { "${feed.id}:${if (it.png != null) "png" else "failed"}" }
        }
        log("icons asked for ${asked.size} sources: ${asked.joinToString(" ")}")
    }

    private suspend fun clear(context: Context) {
        val graph = ReaderGraphs.of(context)
        val feeds = graph.database.readerDao().feeds()
        feeds.forEach { graph.repository.remove(it.id) }
        log("removed ${feeds.size} sources")
    }

    private suspend fun tabs(context: Context) {
        val graph = ReaderGraphs.of(context)
        val icons = graph.database.readerDao().observeTabIconStamps().first().associate { it.tabId to it.fetchedAt }
        graph.tabs.all().forEach { log("tab ${it.id} @${it.position} ${it.url} '${it.title}' name=${it.name} icon=${icons[it.id]}") }
    }

    // A restore's replacing through the bridge, as the launcher calls it, with the sources kept and
    // the given tabs, so it can run while the reader is on screen.
    private suspend fun bridgeTabs(context: Context, urls: List<String>) {
        val config = ReaderGraphs.of(context).backup.export().copy(tabs = urls.map(::ReaderTabConfig))
        val name = ReaderTransfer.write(ReaderFiles.transfer(context), config)
        val authority = ReaderBridge.authority(context.packageName)
        val answer = context.contentResolver.call(authority, ReaderBridge.REPLACE, name, null)
        log("bridge replace -> ${answer?.getString(ReaderBridge.RESULT)}")
    }

    private suspend fun clearTabs(context: Context) {
        val graph = ReaderGraphs.of(context)
        val tabs = graph.tabs.all()
        tabs.forEach { graph.tabs.remove(it.id) }
        log("removed ${tabs.size} tabs")
    }

    // The websites' data and HTTP cache, in bytes, as the reader's switch-off and Clear website data
    // should leave them.
    private fun webData(context: Context) {
        listOf(File(context.dataDir, "app_webview_reader"), File(context.cacheDir, "webview_reader")).forEach { root ->
            log("${root.path}: ${sizeOf(root)} B")
            root.listFiles()?.forEach { child ->
                log("  ${child.name}: ${sizeOf(child)} B")
                child.listFiles()?.forEach { log("    ${it.name}: ${sizeOf(it)} B") }
            }
        }
    }

    // A second collector of the list sees what the screen's sees; it keeps Room observing only while it
    // runs, so it is meant for a reader on screen.
    private suspend fun loadWatch(context: Context, millis: Long) {
        val graph = ReaderGraphs.of(context)
        val emissions = AtomicInteger()
        val redraws = AtomicInteger()
        // Read by the list's collector too, which may run on another thread of the dispatcher.
        val startedAt = AtomicLong()
        coroutineScope {
            val lists = launch {
                var ids: LongArray? = null
                graph.articles.ui.collect { ui ->
                    if (startedAt.get() != 0L) {
                        emissions.incrementAndGet()
                        if (!ui.ids.contentEquals(ids)) redraws.incrementAndGet()
                    }
                    ids = ui.ids
                }
            }
            withTimeoutOrNull(millis) {
                graph.loader.state.collect { state ->
                    if (state.running && startedAt.get() == 0L) {
                        emissions.set(0)
                        redraws.set(0)
                        startedAt.set(SystemClock.elapsedRealtime())
                        log("load started: ${state.kind} total=${state.total}")
                    } else if (!state.running && startedAt.get() != 0L) {
                        val took = SystemClock.elapsedRealtime() - startedAt.get()
                        // The load's articles reach the list only once it has ended.
                        delay(LIST_SETTLE_MILLIS)
                        startedAt.set(0L)
                        val feeds = graph.database.readerDao().feeds()
                        val validators = feeds.count { it.etag != null || it.lastModified != null }
                        log(
                            "load ended in $took ms: kind=${state.kind} total=${state.total} done=${state.done} " +
                                "failed=${state.failed} added=${state.added} list emissions=${emissions.get()} " +
                                "id changes=${redraws.get()}; sources=${feeds.size} with validators=$validators",
                        )
                    }
                }
            }
            lists.cancel()
        }
        log("load-watch over")
    }

    private fun sizeOf(file: File): Long = file.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private suspend fun smoke(context: Context, urls: List<String>, keep: Boolean) {
        val graph = ReaderGraphs.of(context)
        listOf("www.example.cz", "news.example.co.uk", "a.b.example.co.uk", "192.168.1.1").forEach { host ->
            log("registrable $host -> ${graph.http.registrableDomain("https://$host/".toHttpUrl())}")
        }
        val added = ArrayList<Long>()
        urls.forEach { url ->
            val started = System.nanoTime()
            when (val probe = graph.sources.probe(url)) {
                is SourceProbe.Feed -> {
                    val items = probe.fetched.feed.items
                    val images = items.count { it.imageUrl != null }
                    val timed = items.count { it.publishedAt != null }
                    log(
                        "$url -> feed '${probe.title}' ${items.size} items, complete=${probe.fetched.feed.complete}, " +
                            "etag=${probe.fetched.etag != null} lastModified=${probe.fetched.lastModified != null} " +
                            "images=$images timed=$timed in ${(System.nanoTime() - started) / NANOS_PER_MILLI} ms; " +
                            "latest: ${probe.latestTitles}",
                    )
                    val result = graph.sources.add(probe)
                    if (result is AddResult.Added) added.add(result.feedId)
                    if (result is AddResult.Added) again(context, result.feedId)
                }
                else -> log("$url -> $probe")
            }
        }
        added.firstOrNull()?.let { id ->
            graph.icons.refresh(IconOwner.Feed(id))
            val icon = graph.database.readerDao().iconOfFeed(id)
            log("icon of feed $id: ${icon?.png?.size} bytes from ${icon?.sourceUrl}, failedAt=${icon?.failedAt}")
        }
        val articles = graph.database.readerDao().unreadFirstOldest(null, Long.MAX_VALUE, LIMIT).size
        log("unread articles stored: $articles")
        if (!keep) {
            added.forEach { graph.repository.remove(it) }
            log("removed ${added.size} sources")
        }
    }

    // The second fetch of a feed just stored: a 304 by its validators, or unchanged by its fingerprint.
    private suspend fun again(context: Context, feedId: Long) {
        val graph = ReaderGraphs.of(context)
        val feed = graph.database.readerDao().feed(feedId) ?: return
        val request = FeedRequest(feed.url, feed.etag, feed.lastModified, feed.fingerprint)
        val outcome = graph.fetcher.fetch(request, System.currentTimeMillis())
        log("  again ${feed.url}: ${outcome.javaClass.simpleName}")
    }

    private fun rss(items: String) = "<rss version=\"2.0\"><channel><title>Probe</title>$items</channel></rss>"

    private fun log(message: String) {
        Log.i(PlatformReaderLog.TAG, message)
    }

    private companion object {

        const val DB_HOLD_MILLIS = 8_000L

        const val LIST_SETTLE_MILLIS = 1_000L

        const val IMAGE_SLOT = 264

        const val BIG_IMAGE_SLOT = 1920

        const val PLAN_PREFIX = 80

        const val LIMIT = 10_000

        const val NANOS_PER_MILLI = 1_000_000

        const val INVALID_REFERENCE =
            "<item><guid>before</guid><title>Before</title></item>" +
                "<item><guid>broken</guid><title>Broken &#xFFFFFFF; here</title></item>" +
                "<item><guid>after</guid><title>After</title></item>"

        const val ENTITIES = "<?xml version=\"1.0\"?><!DOCTYPE rss [<!ENTITY a \"aaaaaaaaaa\">" +
            "<!ENTITY b \"&a;&a;&a;&a;&a;&a;&a;&a;&a;&a;\"><!ENTITY c \"&b;&b;&b;&b;&b;&b;&b;&b;&b;&b;\">" +
            "<!ENTITY d \"&c;&c;&c;&c;&c;&c;&c;&c;&c;&c;\"><!ENTITY e \"&d;&d;&d;&d;&d;&d;&d;&d;&d;&d;\">]>" +
            "<rss version=\"2.0\"><channel><title>E</title>" +
            "<item><guid>e</guid><title>x&e;y</title></item></channel></rss>"

        const val TRUNCATED = "<rss version=\"2.0\"><channel><title>Cut</title>" +
            "<item><guid>c-1</guid><title>Complete</title></item><item><guid>c-2</guid><title>Cut in the mid"

        const val ATTRIBUTES = 100_000

        val BOM = Char(0xFEFF).toString()

        const val ONE_ITEM = "<item><guid>o-1</guid><title>One</title></item>"

        const val PHP_WARNING = "\n<br />\n<b>Warning</b>:  Cannot modify header information - headers already " +
            "sent in <b>/var/www/feed.php</b> on line <b>12</b><br />\n"

        const val SCRIPT = "<script>var a = 1, b = 2; if (a < b && b > a) document.write(\"</rss>\");</script>"

        const val COMMENTS = "\n<!-- Cached page generated by a plugin on 2026-12-23 -->\n  \n<!-- 0.123 s -->\n\n"

        const val CUT_AFTER_ITEM = "<rss version=\"2.0\"><channel><title>Cut</title>" +
            "<item><guid>c-1</guid><title>Complete</title></item>"

        const val STRAY_END = "<rss version=\"2.0\"><channel><title>Stray</title>" +
            "<item><guid>s-1</guid><title>One</title></item></channel></item></rss>"

        const val CZECH ="<?xml version=\"1.0\" encoding=\"windows-1250\"?><rss version=\"2.0\"><channel>" +
            "<title>Zprávy</title><item><guid>z</guid>" +
            "<title>Příliš žluťoučký kůň úpěl ďábelské ódy</title></item>" +
            "</channel></rss>"
    }
}
