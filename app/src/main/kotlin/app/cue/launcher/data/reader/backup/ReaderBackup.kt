package app.cue.launcher.data.reader.backup

import app.cue.launcher.data.reader.ReaderAddress
import app.cue.launcher.data.reader.ReaderConfig
import app.cue.launcher.data.reader.ReaderFeedConfig
import app.cue.launcher.data.reader.ReaderLimits
import app.cue.launcher.data.reader.ReaderTabConfig
import app.cue.launcher.data.reader.ReaderUrls
import app.cue.launcher.data.reader.db.FeedEntity
import app.cue.launcher.data.reader.db.ReaderLoadDao
import app.cue.launcher.data.reader.db.ReaderTabDao
import app.cue.launcher.data.reader.db.TabEntity
import app.cue.launcher.data.reader.load.ReaderClock
import app.cue.launcher.data.reader.load.ReaderTransactions
import app.cue.launcher.data.reader.load.removeFeed
import app.cue.launcher.data.reader.tabs.TabRules
import app.cue.launcher.data.reader.text.ReaderText
import app.cue.launcher.data.reader.text.ownName

data class ReaderReplaced(
    val removedImages: List<String>,
    val droppedTabs: List<TabEntity>,
    val tabs: List<TabEntity>,
)

// The reader's side of the launcher's backup. Whether the reader is on is the launcher's to say, so
// an export carries no switch and the launcher sets it.
class ReaderBackup(
    private val feeds: ReaderLoadDao,
    private val tabs: ReaderTabDao,
    private val transactions: ReaderTransactions,
    private val clock: ReaderClock,
) {

    // Only what the launcher's own import takes back: a part it would refuse would refuse the whole
    // backup.
    suspend fun export(): ReaderConfig = transactions.run {
        ReaderConfig(
            feeds = feeds.feeds().mapNotNull(::exported).distinctBy { it.url }.take(ReaderLimits.MAX_SOURCES),
            tabs = tabs.tabs().filter { ReaderAddress.isAcceptable(it.url) }.distinctBy { it.url }
                .take(ReaderLimits.MAX_TABS).map { ReaderTabConfig(it.url, it.name?.let(::capped)) },
        )
    }

    // One transaction: a source the file names again keeps its articles and its read state, the
    // others go as Remove takes them, and a new one comes without articles, so its first load brings
    // its newest. The sources and the tabs go in the file's order; a tab that stays keeps its title
    // and icon and takes the file's name, none when the file gives none, and the ones that go are
    // returned, for their websites' data.
    suspend fun replace(config: ReaderConfig): ReaderReplaced = transactions.run {
        val images = replaceFeeds(config.feeds)
        val dropped = replaceTabs(config.tabs)
        ReaderReplaced(images, dropped, tabs.tabs())
    }

    private suspend fun replaceFeeds(files: List<ReaderFeedConfig>): List<String> {
        val now = clock.now()
        val wanted = files.mapNotNull(::imported).distinctBy { it.url }.take(ReaderLimits.MAX_SOURCES)
        val stored = feeds.feeds()
        val kept = wanted.mapTo(HashSet()) { it.url }
        val images = stored.filter { it.url !in kept }.flatMap { feeds.removeFeed(it.id) }
        val byUrl = stored.associateBy { it.url }
        wanted.forEachIndexed { position, source ->
            val known = byUrl[source.url]
            if (known == null) {
                feeds.insertFeed(source.copy(addedAt = now, position = position))
            } else {
                val updated = known.copy(
                    position = position,
                    name = source.name,
                    title = known.title ?: source.title,
                    siteUrl = known.siteUrl ?: source.siteUrl,
                )
                if (updated != known) feeds.updateFeed(updated)
            }
        }
        return images
    }

    private suspend fun replaceTabs(files: List<ReaderTabConfig>): List<TabEntity> {
        val wanted = files.mapNotNull(::imported).distinctBy { it.url }.take(ReaderLimits.MAX_TABS)
        val stored = tabs.tabs()
        val byUrl = LinkedHashMap<String, TabEntity>()
        stored.forEach { byUrl.putIfAbsent(it.url, it) }
        val kept = HashSet<Long>()
        wanted.forEachIndexed { position, tab ->
            val known = byUrl[tab.url]
            if (known == null) {
                tabs.insertTab(tab.copy(position = position))
            } else {
                if (known.position != position) tabs.setTabPosition(known.id, position)
                if (known.name != tab.name) tabs.renameTab(known.id, tab.name)
                kept += known.id
            }
        }
        val dropped = stored.filter { it.id !in kept }
        dropped.forEach { tabs.deleteTab(it.id) }
        return dropped
    }

    private fun exported(feed: FeedEntity): ReaderFeedConfig? = feed.url.takeIf(ReaderAddress::isAcceptable)?.let {
        ReaderFeedConfig(
            url = it,
            title = feed.title?.let(::capped),
            name = feed.name?.let(::capped),
            siteUrl = feed.siteUrl?.takeIf(ReaderAddress::isAcceptable),
        )
    }

    // A title as an OPML file's, a name as Rename's: a blank one is none.
    private fun imported(feed: ReaderFeedConfig): FeedEntity? {
        val url = ReaderUrls.source(feed.url)?.toString() ?: return null
        return FeedEntity(
            url = url,
            title = ownName(feed.title),
            name = ownName(feed.name),
            siteUrl = feed.siteUrl?.let(ReaderUrls::source)?.toString(),
            addedAt = 0,
        )
    }

    private fun imported(tab: ReaderTabConfig): TabEntity? =
        TabRules.addressOf(tab.url)?.let { TabEntity(url = it, name = TabRules.nameOf(tab.name), position = 0) }

    private fun capped(text: String): String = ReaderText.ellipsize(text, ReaderText.FEED_TITLE_MAX)
}
