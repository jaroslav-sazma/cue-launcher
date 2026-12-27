package app.cue.launcher.data.reader.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

// What a load writes and reads, apart so the tests can run the same statements on a plain SQLite.
@Suppress("TooManyFunctions")
interface ReaderLoadDao {

    @Query(ReaderSql.FEEDS)
    suspend fun feeds(): List<FeedEntity>

    @Query(ReaderSql.FEED)
    suspend fun feed(id: Long): FeedEntity?

    @Query(ReaderSql.FEED_BY_URL)
    suspend fun feedByUrl(url: String): FeedEntity?

    @Query(ReaderSql.FEED_COUNT)
    suspend fun feedCount(): Int

    @Insert
    suspend fun insertFeed(feed: FeedEntity): Long

    @Update
    suspend fun updateFeed(feed: FeedEntity)

    @Query(ReaderSql.ENTRIES_OF)
    suspend fun entriesOf(feedId: Long): List<EntryState>

    @Query(ReaderSql.NEWEST_ARTICLE_ID)
    suspend fun newestArticleId(): Long

    @Query(ReaderSql.ARTICLES_BY_URL_KEY)
    suspend fun articlesByUrlKey(urlKeys: List<String>): List<UrlKeyArticle>

    @Query(ReaderSql.KEY_ONLY_URL_KEYS)
    suspend fun keyOnlyUrlKeys(urlKeys: List<String>): List<String>

    @Insert
    suspend fun insertArticles(articles: List<ArticleEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEntries(entries: List<EntryEntity>)

    @Suppress("LongParameterList")
    @Query(ReaderSql.UPDATE_TEXT)
    suspend fun updateText(
        id: Long,
        feedId: Long,
        url: String?,
        urlKey: String?,
        title: String,
        summary: String?,
        imageUrl: String?,
        bigImageUrl: String?,
    )

    @Query(ReaderSql.MARK_ABSENT)
    suspend fun markAbsent(feedId: Long, itemKeys: List<String>, now: Long)

    @Query(ReaderSql.MARK_PRESENT)
    suspend fun markPresent(feedId: Long, itemKeys: List<String>)

    @Query(ReaderSql.OVER_CAP_ARTICLES)
    suspend fun overCap(feedId: Long, cap: Int): List<ArticleImage>

    @Query(ReaderSql.DELETE_ARTICLES)
    suspend fun deleteArticles(ids: List<Long>)

    @Query(ReaderSql.SWEEP)
    suspend fun sweep(now: Long)

    @Query(ReaderSql.APPLY_IMAGE_SIZES)
    suspend fun applyImageSizes()

    @Query(ReaderSql.CLEAR_IMAGE_SIZES)
    suspend fun clearImageSizes()

    @Query(ReaderSql.EXPIRED_IMAGES)
    suspend fun expiredImages(before: Long): List<ArticleImage>

    @Query(ReaderSql.DELETE_EXPIRED)
    suspend fun deleteExpired(before: Long)

    @Query(ReaderSql.FORGET_KEYS)
    suspend fun forgetKeys(before: Long)

    @Query(ReaderSql.ARTICLE_IDS_OF_FEED)
    suspend fun articleIdsOf(feedId: Long): List<Long>

    @Query(ReaderSql.DELETE_FEED)
    suspend fun deleteFeed(id: Long)

    @Query(ReaderSql.READ_AFRESH)
    suspend fun readAfresh(articleIds: List<Long>)

    @Query(ReaderSql.ORPHAN_IMAGES)
    suspend fun orphanImages(ids: List<Long>): List<ArticleImage>

    @Query(ReaderSql.DELETE_ORPHANS)
    suspend fun deleteOrphans(ids: List<Long>)
}

@Dao
@Suppress("TooManyFunctions")
interface ReaderDao : ReaderLoadDao, ReaderTabDao {

    @Query(ReaderSql.FEEDS)
    fun observeFeeds(): Flow<List<FeedEntity>>

    @Query(ReaderSql.UNREAD_KEYS_OLDEST)
    fun unreadOldest(feedId: Long?, upTo: Long): Flow<List<ArticleKey>>

    @Query(ReaderSql.UNREAD_KEYS_NEWEST)
    fun unreadNewest(feedId: Long?, upTo: Long): Flow<List<ArticleKey>>

    @Query(ReaderSql.READ_KEYS_OLDEST)
    fun readOldest(feedId: Long?, from: Long, to: Long, upTo: Long): Flow<List<ArticleKey>>

    @Query(ReaderSql.READ_KEYS_NEWEST)
    fun readNewest(feedId: Long?, from: Long, to: Long, upTo: Long): Flow<List<ArticleKey>>

    @Query(ReaderSql.UNREAD_FIRST_OLDEST)
    suspend fun unreadFirstOldest(feedId: Long?, upTo: Long, limit: Int): List<ArticleRow>

    @Query(ReaderSql.UNREAD_FIRST_NEWEST)
    suspend fun unreadFirstNewest(feedId: Long?, upTo: Long, limit: Int): List<ArticleRow>

    @Query(ReaderSql.READ_FIRST_OLDEST)
    suspend fun readFirstOldest(feedId: Long?, from: Long, to: Long, upTo: Long, limit: Int): List<ArticleRow>

    @Query(ReaderSql.READ_FIRST_NEWEST)
    suspend fun readFirstNewest(feedId: Long?, from: Long, to: Long, upTo: Long, limit: Int): List<ArticleRow>

    @Query(ReaderSql.ARTICLE_ROWS)
    suspend fun articleRows(ids: List<Long>): List<ArticleRow>

    @Query(ReaderSql.UNREAD_COUNTS)
    fun observeUnreadCounts(upTo: Long): Flow<List<UnreadCount>>

    @Query(ReaderSql.HAS_UNREAD)
    suspend fun hasUnread(feedId: Long?, upTo: Long): Boolean

    @Query(ReaderSql.SAVE_IMAGE_SIZE)
    suspend fun saveImageSize(articleId: Long, url: String, width: Int, height: Int)

    @Query(ReaderSql.ARTICLE_STATE)
    suspend fun articleState(id: Long): ArticleState?

    @Query(ReaderSql.SET_STATE)
    suspend fun setState(id: Long, readAt: Long?, sweptAt: Long?)

    @Query(ReaderSql.MARK_ALL_READ)
    suspend fun markAllRead(feedId: Long?, upTo: Long, at: Long): Int

    @Query(ReaderSql.MARK_DAY_READ)
    suspend fun markDayRead(feedId: Long?, from: Long, to: Long, upTo: Long, at: Long): Int

    @Query(ReaderSql.UNDO_MARK)
    suspend fun undoMark(at: Long): Int

    @Query(ReaderSql.RENAME)
    suspend fun rename(id: Long, name: String?)

    @Query(ReaderSql.PREFS)
    fun observePrefs(): Flow<PrefsEntity?>

    @Query(ReaderSql.PREFS)
    suspend fun prefs(): PrefsEntity?

    @Upsert
    suspend fun savePrefs(prefs: PrefsEntity)

    @Query(ReaderSql.ICON_OF_FEED)
    suspend fun iconOfFeed(feedId: Long): IconEntity?

    @Query(ReaderSql.ICON_OF_TAB)
    suspend fun iconOfTab(tabId: Long): IconEntity?

    @Query(ReaderSql.FEED_ICON_STAMPS)
    fun observeFeedIconStamps(): Flow<List<IconStamp>>

    @Query(ReaderSql.FEED_ICON_PNG)
    suspend fun feedIconPng(feedId: Long): ByteArray?

    @Suppress("LongParameterList")
    @Query(ReaderSql.SAVE_ICON)
    suspend fun saveIcon(
        id: Long,
        feedId: Long?,
        tabId: Long?,
        png: ByteArray?,
        sourceUrl: String?,
        etag: String?,
        lastModified: String?,
        fetchedAt: Long?,
        failedAt: Long?,
        tabUrl: String?,
    )

    @Query(ReaderSql.TAB_ICON_STAMPS)
    fun observeTabIconStamps(): Flow<List<TabIconStamp>>

    @Query(ReaderSql.TAB_ICON_PNG)
    suspend fun tabIconPng(tabId: Long): ByteArray?

    @Query(ReaderSql.RETITLE_TAB)
    suspend fun retitleTab(id: Long, url: String, title: String?)
}

// The website tabs, apart like the load's statements, so the tests run them on a plain SQLite.
@Suppress("TooManyFunctions")
interface ReaderTabDao {

    @Query(ReaderSql.TABS)
    fun observeTabs(): Flow<List<TabEntity>>

    @Query(ReaderSql.TABS)
    suspend fun tabs(): List<TabEntity>

    @Query(ReaderSql.TAB)
    suspend fun tab(id: Long): TabEntity?

    @Query(ReaderSql.TAB_BY_URL)
    suspend fun tabByUrl(url: String): TabEntity?

    @Query(ReaderSql.TAB_COUNT)
    suspend fun tabCount(): Int

    @Query(ReaderSql.NEXT_TAB_POSITION)
    suspend fun nextTabPosition(): Int

    @Insert
    suspend fun insertTab(tab: TabEntity): Long

    @Query(ReaderSql.SET_TAB_POSITION)
    suspend fun setTabPosition(id: Long, position: Int)

    @Query(ReaderSql.READDRESS_TAB)
    suspend fun readdressTab(id: Long, url: String)

    @Query(ReaderSql.RENAME_TAB)
    suspend fun renameTab(id: Long, name: String?)

    @Query(ReaderSql.DELETE_TAB_ICON)
    suspend fun deleteTabIcon(tabId: Long)

    @Query(ReaderSql.DELETE_TAB)
    suspend fun deleteTab(id: Long)
}
