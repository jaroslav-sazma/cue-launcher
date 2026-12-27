package app.cue.launcher.data.reader.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import app.cue.launcher.data.reader.net.FetchError

enum class FeedStatus { NEW, OK, PARTIAL, ERROR }

@Entity(tableName = "feed", indices = [Index(value = ["url"], unique = true)])
data class FeedEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val siteUrl: String? = null,
    // The feed's own title, or the one an OPML file gave until the feed sends its own.
    val title: String? = null,
    val name: String? = null,
    val etag: String? = null,
    val lastModified: String? = null,
    val fingerprint: String? = null,
    val lastAttemptAt: Long? = null,
    val lastSuccessAt: Long? = null,
    // The last load whose document was complete; null makes the next one the feed's first load,
    // however many partial ones came before.
    val completedAt: Long? = null,
    val status: FeedStatus = FeedStatus.NEW,
    val error: FetchError? = null,
    val httpStatus: Int? = null,
    val retryNotBefore: Long? = null,
    val gone: Boolean = false,
    val addedAt: Long,
    // Sources of one position, as version 1 left them all, go in the order they were added.
    @ColumnInfo(defaultValue = "0") val position: Int = 0,
)

// What a feed lists or listed. The key outlives the article: once its content is gone (articleId
// null) only the key stays, so the item never comes back as new while the feed still offers it.
@Entity(
    tableName = "entry",
    primaryKeys = ["feedId", "itemKey"],
    foreignKeys = [
        ForeignKey(
            entity = FeedEntity::class,
            parentColumns = ["id"],
            childColumns = ["feedId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ArticleEntity::class,
            parentColumns = ["id"],
            childColumns = ["articleId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [Index(value = ["articleId", "feedId"]), Index(value = ["urlKey"])],
)
data class EntryEntity(
    val feedId: Long,
    val itemKey: String,
    val urlKey: String?,
    val articleId: Long?,
    val absentSince: Long? = null,
)

// The content, one row per article however many feeds list it; it lives only until it is read and
// archived, or pushed out by the limit of unread. The list's index carries every column of its keys,
// so the whole list is read from the index alone.
@Entity(
    tableName = "article",
    indices = [
        Index(value = ["sweptAt", "publishedAt", "id", "readAt", "imageUrl", "bigImage"]),
        Index(value = ["urlKey"]),
        Index(value = ["readAt"]),
    ],
)
data class ArticleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String?,
    val urlKey: String?,
    val title: String,
    val summary: String?,
    val imageUrl: String?,
    val publishedAt: Long,
    val firstSeenAt: Long,
    val readAt: Long? = null,
    // Set by the load after the article was read: from then on it is in the archive.
    val sweptAt: Long? = null,
    val bigImageUrl: String? = null,
    val imageWidth: Int? = null,
    val imageHeight: Int? = null,
    // Only a load sets it, from a declared width as the article is stored or from a measured one at the
    // next load, so a card never grows while the list is on screen.
    @ColumnInfo(defaultValue = "0") val bigImage: Boolean = false,
)

// Sizes measured while the list was on screen, until the next load moves them to their articles. A
// table of its own: a write to article would make every observer of the list read it again, once for
// each picture shown.
@Entity(tableName = "image_size")
data class ImageSizeEntity(@PrimaryKey val articleId: Long, val url: String, val width: Int, val height: Int)

@Entity(tableName = "tab")
data class TabEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val title: String? = null,
    val name: String? = null,
    val position: Int,
)

// A site's icon in the database rather than in files: nothing left behind on disk, gone with its
// owner, and never trimmed by the system the way cacheDir is.
@Entity(
    tableName = "icon",
    foreignKeys = [
        ForeignKey(
            entity = FeedEntity::class,
            parentColumns = ["id"],
            childColumns = ["feedId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = TabEntity::class,
            parentColumns = ["id"],
            childColumns = ["tabId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["feedId"], unique = true), Index(value = ["tabId"], unique = true)],
)
@Suppress("LongParameterList")
class IconEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val feedId: Long? = null,
    val tabId: Long? = null,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB) val png: ByteArray? = null,
    val sourceUrl: String? = null,
    val etag: String? = null,
    val lastModified: String? = null,
    val fetchedAt: Long? = null,
    val failedAt: Long? = null,
)

enum class SortOrder { OLDEST_FIRST, NEWEST_FIRST }

enum class StatusFilter { UNREAD, READ }

@Entity(
    tableName = "prefs",
    foreignKeys = [
        ForeignKey(
            entity = FeedEntity::class,
            parentColumns = ["id"],
            childColumns = ["sourceFeedId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [Index(value = ["sourceFeedId"])],
)
data class PrefsEntity(
    @PrimaryKey val id: Int = PREFS_ROW,
    val sortOrder: SortOrder = SortOrder.OLDEST_FIRST,
    val statusFilter: StatusFilter = StatusFilter.UNREAD,
    // Null for all sources; a removed source sets it back to null by itself.
    val sourceFeedId: Long? = null,
)

const val PREFS_ROW = 0

data class EntryState(
    val itemKey: String,
    val urlKey: String?,
    val articleId: Long?,
    val absentSince: Long?,
)

data class UrlKeyArticle(val id: Long, val urlKey: String)

// What the whole list's days, segments, placeholders and big cards are drawn from. The time is the one
// the list goes by: when an unread article was published, when a read one was read.
data class ArticleKey(
    val id: Long,
    val time: Long,
    val read: Boolean = false,
    val hasImage: Boolean = false,
    val bigImage: Boolean = false,
)

data class ArticleImage(val id: Long, val imageUrl: String?, val bigImageUrl: String?) {
    val urls: List<String> get() = listOfNotNull(imageUrl, bigImageUrl).distinct()
}

data class ArticleRow(
    val id: Long,
    val url: String?,
    val title: String,
    val summary: String?,
    val imageUrl: String?,
    val publishedAt: Long,
    val readAt: Long?,
    val sweptAt: Long?,
    val feedId: Long?,
    val bigImageUrl: String? = null,
    val bigImage: Boolean = false,
    // The thumbnail is still to be measured once it shows.
    val measure: Boolean = false,
)

data class ArticleState(val readAt: Long?, val sweptAt: Long?)

// Without a source, the count of all unread articles.
data class UnreadCount(val feedId: Long?, val count: Int)

data class IconStamp(val feedId: Long, val fetchedAt: Long?)

data class TabIconStamp(val tabId: Long, val fetchedAt: Long?)
