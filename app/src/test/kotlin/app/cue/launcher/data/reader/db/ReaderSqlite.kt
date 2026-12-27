package app.cue.launcher.data.reader.db

import app.cue.launcher.data.reader.REPOSITORY
import app.cue.launcher.data.reader.load.ReaderTransactions
import app.cue.launcher.data.reader.net.FetchError
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet
import java.sql.Types

// reader.db as Room creates it, from the exported schema, on a real SQLite: the statements of
// ReaderSql run here as they are, with Room's :name parameters bound by name and its lists expanded.
class ReaderSqlite : AutoCloseable {

    val connection: Connection = DriverManager.getConnection("jdbc:sqlite::memory:")

    init {
        connection.createStatement().use { statement ->
            statement.execute("PRAGMA foreign_keys = ON")
            schema().forEach(statement::execute)
        }
    }

    fun <T> query(sql: String, args: Map<String, Any?> = emptyMap(), row: (ResultSet) -> T): List<T> {
        val (text, values) = bind(sql, args)
        return connection.prepareStatement(text).use { statement ->
            values.forEachIndexed { index, value -> set(statement, index + 1, value) }
            statement.executeQuery().use { rows ->
                buildList {
                    while (rows.next()) add(row(rows))
                }
            }
        }
    }

    fun execute(sql: String, args: Map<String, Any?> = emptyMap()): Int {
        val (text, values) = bind(sql, args)
        return connection.prepareStatement(text).use { statement ->
            values.forEachIndexed { index, value -> set(statement, index + 1, value) }
            statement.executeUpdate()
        }
    }

    fun insert(sql: String, values: List<Any?>): Long = connection.prepareStatement(sql).use { statement ->
        values.forEachIndexed { index, value -> set(statement, index + 1, value) }
        statement.executeUpdate()
        connection.createStatement().use { lookup ->
            lookup.executeQuery("SELECT last_insert_rowid()").use { rows ->
                rows.next()
                rows.getLong(1)
            }
        }
    }

    fun plan(sql: String, args: Map<String, Any?>): List<String> =
        query("EXPLAIN QUERY PLAN $sql", args) { it.getString("detail") }

    override fun close() = connection.close()

    private fun bind(sql: String, args: Map<String, Any?>): Pair<String, List<Any?>> {
        val values = ArrayList<Any?>()
        val text = PARAMETER.replace(sql) { match ->
            val name = match.groupValues[1]
            require(name in args) { "no value for :$name" }
            when (val value = args[name]) {
                is Collection<*> -> value.joinToString(", ") { values.add(it); "?" }
                else -> {
                    values.add(value)
                    "?"
                }
            }
        }
        return text to values
    }

    private fun set(statement: java.sql.PreparedStatement, index: Int, value: Any?) {
        when (value) {
            null -> statement.setNull(index, Types.NULL)
            is Long -> statement.setLong(index, value)
            is Int -> statement.setInt(index, value)
            is Boolean -> statement.setInt(index, if (value) 1 else 0)
            is String -> statement.setString(index, value)
            is ByteArray -> statement.setBytes(index, value)
            is Enum<*> -> statement.setString(index, value.name)
            else -> error("cannot bind ${value::class}")
        }
    }

    private fun schema(): List<String> {
        val database = Json.parseToJsonElement(SCHEMA.readText()).jsonObject.getValue("database").jsonObject
        check(database.getValue("version").jsonPrimitive.content.toInt() == READER_DATABASE_VERSION)
        return database.getValue("entities").jsonArray.flatMap { element ->
            val entity = element as JsonObject
            val table = entity.getValue("tableName").jsonPrimitive.content
            val indices = entity["indices"]?.jsonArray.orEmpty().map { it.jsonObject.getValue("createSql") }
            (listOf(entity.getValue("createSql")) + indices)
                .map { it.jsonPrimitive.content.replace("\${TABLE_NAME}", table) }
        }
    }

    companion object {

        val SCHEMA = File(
            REPOSITORY,
            "app/schemas/app.cue.launcher.data.reader.db.ReaderDatabase/$READER_DATABASE_VERSION.json",
        )

        private val PARAMETER = Regex(""":(\w+)""")
    }
}

// The load's statements on the plain SQLite, through ReaderSql like Room's generated code; only the
// inserts and the update, which Room writes itself, are spelled out here.
@Suppress("TooManyFunctions")
class JdbcLoadDao(private val db: ReaderSqlite) : ReaderLoadDao {

    override suspend fun feeds(): List<FeedEntity> = db.query(ReaderSql.FEEDS, row = ::feedOf)

    override suspend fun feed(id: Long): FeedEntity? =
        db.query(ReaderSql.FEED, mapOf("id" to id), ::feedOf).singleOrNull()

    override suspend fun feedByUrl(url: String): FeedEntity? =
        db.query(ReaderSql.FEED_BY_URL, mapOf("url" to url), ::feedOf).singleOrNull()

    override suspend fun feedCount(): Int = db.query(ReaderSql.FEED_COUNT) { it.getInt(1) }.single()

    override suspend fun newestArticleId(): Long = db.query(ReaderSql.NEWEST_ARTICLE_ID) { it.getLong(1) }.single()

    override suspend fun insertFeed(feed: FeedEntity): Long = db.insert(
        "INSERT INTO feed (url, siteUrl, title, name, etag, lastModified, fingerprint, lastAttemptAt, lastSuccessAt, " +
            "completedAt, status, error, httpStatus, retryNotBefore, gone, addedAt, position) " +
            "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
        feedValues(feed),
    )

    override suspend fun updateFeed(feed: FeedEntity) {
        db.execute(
            "UPDATE feed SET url = :url, siteUrl = :siteUrl, title = :title, name = :name, etag = :etag, " +
                "lastModified = :lastModified, fingerprint = :fingerprint, lastAttemptAt = :lastAttemptAt, " +
                "lastSuccessAt = :lastSuccessAt, completedAt = :completedAt, status = :status, error = :error, " +
                "httpStatus = :httpStatus, retryNotBefore = :retryNotBefore, gone = :gone, addedAt = :addedAt, " +
                "position = :position WHERE id = :id",
            FEED_COLUMNS.zip(feedValues(feed)).toMap() + ("id" to feed.id),
        )
    }

    override suspend fun nextFeedPosition(): Int = db.query(ReaderSql.NEXT_FEED_POSITION) { it.getInt(1) }.single()

    override suspend fun setFeedPosition(id: Long, position: Int) {
        db.execute(ReaderSql.SET_FEED_POSITION, mapOf("id" to id, "position" to position))
    }

    override suspend fun entriesOf(feedId: Long): List<EntryState> =
        db.query(ReaderSql.ENTRIES_OF, mapOf("feedId" to feedId)) {
            EntryState(
                itemKey = it.getString("itemKey"),
                urlKey = it.getString("urlKey"),
                articleId = it.long("articleId"),
                absentSince = it.long("absentSince"),
            )
        }

    override suspend fun articlesByUrlKey(urlKeys: List<String>): List<UrlKeyArticle> =
        db.query(ReaderSql.ARTICLES_BY_URL_KEY, mapOf("urlKeys" to urlKeys)) {
            UrlKeyArticle(it.getLong("id"), it.getString("urlKey"))
        }

    override suspend fun keyOnlyUrlKeys(urlKeys: List<String>): List<String> =
        db.query(ReaderSql.KEY_ONLY_URL_KEYS, mapOf("urlKeys" to urlKeys)) { it.getString(1) }

    override suspend fun insertArticles(articles: List<ArticleEntity>): List<Long> = articles.map { article ->
        db.insert(
            "INSERT INTO article (url, urlKey, title, summary, imageUrl, publishedAt, firstSeenAt, readAt, sweptAt, " +
                "bigImageUrl, imageWidth, imageHeight, bigImage) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",
            listOf(
                article.url, article.urlKey, article.title, article.summary, article.imageUrl, article.publishedAt,
                article.firstSeenAt, article.readAt, article.sweptAt, article.bigImageUrl, article.imageWidth,
                article.imageHeight, article.bigImage,
            ),
        )
    }

    override suspend fun insertEntries(entries: List<EntryEntity>) {
        entries.forEach { entry ->
            db.insert(
                "INSERT OR IGNORE INTO entry (feedId, itemKey, urlKey, articleId, absentSince) VALUES (?,?,?,?,?)",
                listOf(entry.feedId, entry.itemKey, entry.urlKey, entry.articleId, entry.absentSince),
            )
        }
    }

    override suspend fun updateText(
        id: Long,
        feedId: Long,
        url: String?,
        urlKey: String?,
        title: String,
        summary: String?,
        imageUrl: String?,
        bigImageUrl: String?,
    ) {
        db.execute(
            ReaderSql.UPDATE_TEXT,
            mapOf(
                "id" to id,
                "feedId" to feedId,
                "url" to url,
                "urlKey" to urlKey,
                "title" to title,
                "summary" to summary,
                "imageUrl" to imageUrl,
                "bigImageUrl" to bigImageUrl,
            ),
        )
    }

    override suspend fun markAbsent(feedId: Long, itemKeys: List<String>, now: Long) {
        db.execute(ReaderSql.MARK_ABSENT, mapOf("feedId" to feedId, "itemKeys" to itemKeys, "now" to now))
    }

    override suspend fun markPresent(feedId: Long, itemKeys: List<String>) {
        db.execute(ReaderSql.MARK_PRESENT, mapOf("feedId" to feedId, "itemKeys" to itemKeys))
    }

    override suspend fun overCap(feedId: Long, cap: Int): List<ArticleImage> =
        db.query(ReaderSql.OVER_CAP_ARTICLES, mapOf("feedId" to feedId, "cap" to cap), ::imageOf)

    override suspend fun deleteArticles(ids: List<Long>) {
        db.execute(ReaderSql.DELETE_ARTICLES, mapOf("ids" to ids))
    }

    override suspend fun sweep(now: Long) {
        db.execute(ReaderSql.SWEEP, mapOf("now" to now))
    }

    override suspend fun applyImageSizes() {
        db.execute(ReaderSql.APPLY_IMAGE_SIZES)
    }

    override suspend fun clearImageSizes() {
        db.execute(ReaderSql.CLEAR_IMAGE_SIZES)
    }

    override suspend fun expiredImages(before: Long): List<ArticleImage> =
        db.query(ReaderSql.EXPIRED_IMAGES, mapOf("before" to before), ::imageOf)

    override suspend fun deleteExpired(before: Long) {
        db.execute(ReaderSql.DELETE_EXPIRED, mapOf("before" to before))
    }

    override suspend fun forgetKeys(before: Long) {
        db.execute(ReaderSql.FORGET_KEYS, mapOf("before" to before))
    }

    override suspend fun articleIdsOf(feedId: Long): List<Long> =
        db.query(ReaderSql.ARTICLE_IDS_OF_FEED, mapOf("feedId" to feedId)) { it.getLong(1) }

    override suspend fun deleteFeed(id: Long) {
        db.execute(ReaderSql.DELETE_FEED, mapOf("id" to id))
    }

    override suspend fun readAfresh(articleIds: List<Long>) {
        db.execute(ReaderSql.READ_AFRESH, mapOf("articleIds" to articleIds))
    }

    override suspend fun orphanImages(ids: List<Long>): List<ArticleImage> =
        db.query(ReaderSql.ORPHAN_IMAGES, mapOf("ids" to ids), ::imageOf)

    private fun imageOf(row: ResultSet) =
        ArticleImage(row.getLong("id"), row.getString("imageUrl"), row.getString("bigImageUrl"))

    override suspend fun deleteOrphans(ids: List<Long>) {
        db.execute(ReaderSql.DELETE_ORPHANS, mapOf("ids" to ids))
    }

    private fun feedValues(feed: FeedEntity): List<Any?> = listOf(
        feed.url, feed.siteUrl, feed.title, feed.name, feed.etag, feed.lastModified, feed.fingerprint,
        feed.lastAttemptAt, feed.lastSuccessAt, feed.completedAt, feed.status, feed.error, feed.httpStatus,
        feed.retryNotBefore, feed.gone, feed.addedAt, feed.position,
    )

    private fun feedOf(row: ResultSet) = FeedEntity(
        id = row.getLong("id"),
        url = row.getString("url"),
        siteUrl = row.getString("siteUrl"),
        title = row.getString("title"),
        name = row.getString("name"),
        etag = row.getString("etag"),
        lastModified = row.getString("lastModified"),
        fingerprint = row.getString("fingerprint"),
        lastAttemptAt = row.long("lastAttemptAt"),
        lastSuccessAt = row.long("lastSuccessAt"),
        completedAt = row.long("completedAt"),
        status = FeedStatus.valueOf(row.getString("status")),
        error = row.getString("error")?.let(FetchError::valueOf),
        httpStatus = row.getObject("httpStatus")?.let { (it as Number).toInt() },
        retryNotBefore = row.long("retryNotBefore"),
        gone = row.getInt("gone") != 0,
        addedAt = row.getLong("addedAt"),
        position = row.getInt("position"),
    )

    private companion object {
        val FEED_COLUMNS = listOf(
            "url", "siteUrl", "title", "name", "etag", "lastModified", "fingerprint", "lastAttemptAt", "lastSuccessAt",
            "completedAt", "status", "error", "httpStatus", "retryNotBefore", "gone", "addedAt", "position",
        )
    }
}

fun ResultSet.long(column: String): Long? = getObject(column)?.let { (it as Number).toLong() }

// One transaction at a time on the one connection, as Room's single writer has it. The store never
// nests them.
class JdbcTransactions(private val db: ReaderSqlite) : ReaderTransactions {

    private val writer = Mutex()

    override suspend fun <T> run(block: suspend () -> T): T = writer.withLock {
        db.connection.autoCommit = false
        try {
            block().also { db.connection.commit() }
        } catch (e: Throwable) {
            db.connection.rollback()
            throw e
        } finally {
            db.connection.autoCommit = true
        }
    }
}
