package app.cue.launcher.data.reader.icons

import app.cue.launcher.data.reader.db.IconEntity
import app.cue.launcher.data.reader.db.ReaderDao
import app.cue.launcher.data.reader.text.ReaderText

class RoomIconStore(private val dao: ReaderDao) : IconStore {

    override suspend fun pageOf(owner: IconOwner): String? = when (owner) {
        is IconOwner.Feed -> dao.feed(owner.id)?.let { it.siteUrl ?: IconRules.pageOf(it.url)?.toString() }
        is IconOwner.Tab -> dao.tab(owner.id)?.url
    }

    override suspend fun iconOf(owner: IconOwner): IconEntity? = when (owner) {
        is IconOwner.Feed -> dao.iconOfFeed(owner.id)
        is IconOwner.Tab -> dao.iconOfTab(owner.id)
    }

    override suspend fun save(owner: IconOwner, icon: IconEntity, page: String) = dao.saveIcon(
        icon.id, icon.feedId, icon.tabId, icon.png, icon.sourceUrl, icon.etag, icon.lastModified, icon.fetchedAt,
        icon.failedAt, tabUrl = page.takeIf { owner is IconOwner.Tab },
    )

    override suspend fun retitle(owner: IconOwner, title: String?, page: String) {
        if (owner is IconOwner.Tab) {
            dao.retitleTab(owner.id, page, title?.let { ReaderText.ellipsize(it, ReaderText.FEED_TITLE_MAX) })
        }
    }
}
