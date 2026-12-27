package app.cue.launcher.data.reader.db

import app.cue.launcher.data.reader.feed.FeedImages.BIG_MIN_WIDTH

// Every statement of reader.db in one place, so the JVM tests run the very text Room compiles, its
// query plans and the load's rules, against a real SQLite.
object ReaderSql {

    const val FEEDS = "SELECT * FROM feed ORDER BY position, id"

    const val NEXT_FEED_POSITION = "SELECT COALESCE(MAX(position) + 1, 0) FROM feed"

    const val SET_FEED_POSITION = "UPDATE feed SET position = :position WHERE id = :id"

    const val FEED = "SELECT * FROM feed WHERE id = :id"

    const val FEED_BY_URL = "SELECT * FROM feed WHERE url = :url"

    const val FEED_COUNT = "SELECT COUNT(*) FROM feed"

    const val ENTRIES_OF =
        "SELECT itemKey, urlKey, articleId, absentSince FROM entry WHERE feedId = :feedId"

    const val NEWEST_ARTICLE_ID = "SELECT IFNULL(MAX(id), 0) FROM article"

    const val ARTICLES_BY_URL_KEY = "SELECT id, urlKey FROM article WHERE urlKey IN (:urlKeys) ORDER BY id"

    const val KEY_ONLY_URL_KEYS =
        "SELECT DISTINCT urlKey FROM entry WHERE articleId IS NULL AND urlKey IN (:urlKeys)"

    // An article several sources list is whole from the one its card names (ROW); its time never moves.
    // A link to another page stays out, since urlKey would no longer be the article's. A new thumbnail
    // drops the old one's measured size, and the big card follows what is left. An unchanged item
    // writes nothing, so Room's triggers tell no list to query again.
    const val UPDATE_TEXT =
        "UPDATE article SET url = CASE WHEN urlKey IS :urlKey THEN :url ELSE url END, " +
            "title = :title, summary = :summary, " +
            "imageWidth = CASE WHEN imageUrl IS :imageUrl THEN imageWidth END, " +
            "imageHeight = CASE WHEN imageUrl IS :imageUrl THEN imageHeight END, " +
            "bigImage = :bigImageUrl IS NOT NULL " +
            "OR (imageUrl IS :imageUrl AND IFNULL(imageWidth, 0) >= $BIG_MIN_WIDTH), " +
            "imageUrl = :imageUrl, bigImageUrl = :bigImageUrl WHERE id = :id " +
            "AND :feedId = (SELECT MIN(e.feedId) FROM entry e WHERE e.articleId = :id) " +
            "AND (title IS NOT :title OR summary IS NOT :summary OR imageUrl IS NOT :imageUrl " +
            "OR bigImageUrl IS NOT :bigImageUrl OR (urlKey IS :urlKey AND url IS NOT :url))"

    const val MARK_ABSENT =
        "UPDATE entry SET absentSince = :now WHERE feedId = :feedId AND absentSince IS NULL AND itemKey IN (:itemKeys)"

    const val MARK_PRESENT =
        "UPDATE entry SET absentSince = NULL WHERE feedId = :feedId AND absentSince IS NOT NULL " +
            "AND itemKey IN (:itemKeys)"

    // The feed's unread over the limit, oldest first: they go whole, whichever other feed lists them,
    // and their entries keep the keys.
    private const val OVER_CAP =
        "SELECT a.id FROM article a JOIN entry e ON e.articleId = a.id WHERE e.feedId = :feedId " +
            "AND a.readAt IS NULL ORDER BY a.publishedAt DESC, a.id DESC LIMIT -1 OFFSET :cap"

    const val OVER_CAP_ARTICLES = "SELECT id, imageUrl, bigImageUrl FROM article WHERE id IN ($OVER_CAP)"

    const val DELETE_ARTICLES = "DELETE FROM article WHERE id IN (:ids)"

    const val SWEEP = "UPDATE article SET sweptAt = :now WHERE sweptAt IS NULL AND readAt IS NOT NULL"

    const val SAVE_IMAGE_SIZE =
        "INSERT OR REPLACE INTO image_size (articleId, url, width, height) VALUES (:articleId, :url, :width, :height)"

    private const val MEASURED = "FROM image_size s WHERE s.articleId = article.id)"

    // Only for the thumbnail the size was read from: a load may have given the article another one since.
    const val APPLY_IMAGE_SIZES =
        "UPDATE article SET imageWidth = (SELECT s.width $MEASURED, imageHeight = (SELECT s.height $MEASURED, " +
            "bigImage = bigImage OR (SELECT s.width $MEASURED >= $BIG_MIN_WIDTH " +
            "WHERE id IN (SELECT articleId FROM image_size) AND imageUrl = (SELECT s.url $MEASURED"

    const val CLEAR_IMAGE_SIZES = "DELETE FROM image_size"

    const val EXPIRED_IMAGES =
        "SELECT id, imageUrl, bigImageUrl FROM article " +
            "WHERE imageUrl IS NOT NULL AND sweptAt IS NOT NULL AND readAt < :before"

    const val DELETE_EXPIRED = "DELETE FROM article WHERE sweptAt IS NOT NULL AND readAt < :before"

    const val FORGET_KEYS = "DELETE FROM entry WHERE articleId IS NULL AND absentSince < :before"

    const val ARTICLE_IDS_OF_FEED = "SELECT articleId FROM entry WHERE feedId = :feedId AND articleId IS NOT NULL"

    const val DELETE_FEED = "DELETE FROM feed WHERE id = :id"

    const val READ_AFRESH =
        "UPDATE feed SET etag = NULL, lastModified = NULL, fingerprint = NULL " +
            "WHERE id IN (SELECT feedId FROM entry WHERE articleId IN (:articleIds))"

    private const val ORPHAN = "id IN (:ids) AND NOT EXISTS (SELECT 1 FROM entry WHERE entry.articleId = article.id)"

    const val ORPHAN_IMAGES = "SELECT id, imageUrl, bigImageUrl FROM article WHERE imageUrl IS NOT NULL AND $ORPHAN"

    const val DELETE_ORPHANS = "DELETE FROM article WHERE $ORPHAN"

    private const val SOURCE =
        "(:feedId IS NULL OR EXISTS (SELECT 1 FROM entry e WHERE e.articleId = a.id AND e.feedId = :feedId))"

    private const val KEY_FLAGS =
        "a.readAt IS NOT NULL AS read, a.imageUrl IS NOT NULL AS hasImage, a.bigImage AS bigImage FROM article a"

    private const val UNREAD_KEY = "SELECT a.id AS id, a.publishedAt AS time, $KEY_FLAGS"

    private const val READ_KEY = "SELECT a.id AS id, a.readAt AS time, $KEY_FLAGS"

    private const val OLDEST = "ORDER BY a.publishedAt ASC, a.id ASC"

    private const val NEWEST = "ORDER BY a.publishedAt DESC, a.id DESC"

    private const val LAST_READ = "ORDER BY a.readAt DESC, a.id DESC"

    // While a load holds its articles back, every list, count and mark stops at :upTo (LoadState).
    private const val UNREAD = "a.sweptAt IS NULL AND a.id <= :upTo AND $SOURCE"

    private const val READ = "a.readAt >= :from AND a.readAt < :to AND a.id <= :upTo AND $SOURCE"

    const val UNREAD_KEYS_OLDEST = "$UNREAD_KEY WHERE $UNREAD $OLDEST"

    const val UNREAD_KEYS_NEWEST = "$UNREAD_KEY WHERE $UNREAD $NEWEST"

    const val READ_KEYS = "$READ_KEY WHERE $READ $LAST_READ"

    private const val ROW =
        "SELECT a.id AS id, a.url AS url, a.title AS title, a.summary AS summary, a.imageUrl AS imageUrl, " +
            "a.publishedAt AS publishedAt, a.readAt AS readAt, a.sweptAt AS sweptAt, " +
            "(SELECT MIN(e.feedId) FROM entry e WHERE e.articleId = a.id) AS feedId, " +
            "a.bigImageUrl AS bigImageUrl, a.bigImage AS bigImage, " +
            "a.bigImageUrl IS NULL AND a.imageUrl IS NOT NULL AND a.imageWidth IS NULL AND a.sweptAt IS NULL " +
            "AS measure FROM article a"

    const val UNREAD_FIRST_OLDEST = "$ROW WHERE $UNREAD $OLDEST LIMIT :limit"

    const val UNREAD_FIRST_NEWEST = "$ROW WHERE $UNREAD $NEWEST LIMIT :limit"

    const val READ_FIRST = "$ROW WHERE $READ $LAST_READ LIMIT :limit"

    const val ARTICLE_ROWS = "$ROW WHERE a.id IN (:ids)"

    // Each source's unread, and in the row without a source the articles themselves: one listed by two
    // sources counts once there.
    const val UNREAD_COUNTS =
        "SELECT e.feedId AS feedId, COUNT(DISTINCT e.articleId) AS count FROM entry e " +
            "JOIN article a ON a.id = e.articleId WHERE a.readAt IS NULL AND a.id <= :upTo GROUP BY e.feedId " +
            "UNION ALL SELECT NULL AS feedId, COUNT(*) AS count FROM article a " +
            "WHERE a.readAt IS NULL AND a.id <= :upTo"

    const val ARTICLE_STATE = "SELECT readAt, sweptAt FROM article WHERE id = :id"

    const val SET_STATE = "UPDATE article SET readAt = :readAt, sweptAt = :sweptAt WHERE id = :id"

    // A batch is its own time stamp, unique per batch, so undoing it touches exactly what it marked
    // and nothing marked since.
    const val MARK_ALL_READ =
        "UPDATE article SET readAt = :at WHERE readAt IS NULL AND sweptAt IS NULL AND id <= :upTo " +
            "AND (:feedId IS NULL OR " +
            "EXISTS (SELECT 1 FROM entry e WHERE e.articleId = article.id AND e.feedId = :feedId))"

    const val MARK_DAY_READ =
        "UPDATE article SET readAt = :at WHERE sweptAt IS NULL AND publishedAt >= :from AND publishedAt < :to " +
            "AND readAt IS NULL AND id <= :upTo AND (:feedId IS NULL OR " +
            "EXISTS (SELECT 1 FROM entry e WHERE e.articleId = article.id AND e.feedId = :feedId))"

    const val HAS_UNREAD =
        "SELECT EXISTS (SELECT 1 FROM article a WHERE a.readAt IS NULL AND $UNREAD)"

    const val UNDO_MARK = "UPDATE article SET readAt = NULL, sweptAt = NULL WHERE readAt = :at"

    const val RENAME = "UPDATE feed SET name = :name WHERE id = :id"

    const val PREFS = "SELECT * FROM prefs WHERE id = $PREFS_ROW"

    const val ICON_OF_FEED = "SELECT * FROM icon WHERE feedId = :feedId"

    const val ICON_OF_TAB = "SELECT * FROM icon WHERE tabId = :tabId"

    // Only which source has a picture and since when, so a new icon redraws its owner without the
    // pictures themselves being read again for every change of the table.
    const val FEED_ICON_STAMPS = "SELECT feedId, fetchedAt FROM icon WHERE feedId IS NOT NULL AND png IS NOT NULL"

    const val FEED_ICON_PNG = "SELECT png FROM icon WHERE feedId = :feedId"

    const val TAB_ICON_STAMPS = "SELECT tabId, fetchedAt FROM icon WHERE tabId IS NOT NULL AND png IS NOT NULL"

    const val TAB_ICON_PNG = "SELECT png FROM icon WHERE tabId = :tabId"

    const val DELETE_TAB_ICON = "DELETE FROM icon WHERE tabId = :tabId"

    // Only while its owner is there, in one statement: an icon fetched for a source or a tab removed
    // on the way would otherwise fail the foreign key, and one fetched for a tab's old address would
    // stand for its new one. An id of 0 is a new row.
    const val SAVE_ICON =
        "INSERT OR REPLACE INTO icon (id, feedId, tabId, png, sourceUrl, etag, lastModified, fetchedAt, failedAt) " +
            "SELECT NULLIF(:id, 0), :feedId, :tabId, :png, :sourceUrl, :etag, :lastModified, :fetchedAt, :failedAt " +
            "WHERE EXISTS (SELECT 1 FROM feed WHERE id = :feedId) " +
            "OR EXISTS (SELECT 1 FROM tab WHERE id = :tabId AND url = :tabUrl)"

    const val TABS = "SELECT * FROM tab ORDER BY position, id"

    const val TAB = "SELECT * FROM tab WHERE id = :id"

    const val RETITLE_TAB = "UPDATE tab SET title = :title WHERE id = :id AND url = :url"

    const val TAB_BY_URL = "SELECT * FROM tab WHERE url = :url"

    const val TAB_COUNT = "SELECT COUNT(*) FROM tab"

    const val NEXT_TAB_POSITION = "SELECT COALESCE(MAX(position) + 1, 0) FROM tab"

    const val SET_TAB_POSITION = "UPDATE tab SET position = :position WHERE id = :id"

    const val READDRESS_TAB = "UPDATE tab SET url = :url, title = NULL WHERE id = :id"

    const val RENAME_TAB = "UPDATE tab SET name = :name WHERE id = :id"

    const val DELETE_TAB = "DELETE FROM tab WHERE id = :id"
}
