package app.cue.launcher.tv.news

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Entity(tableName = "news_show")
data class NewsShowEntity(
    @PrimaryKey val id: String,
    val title: String,
    val series: Boolean,
    val year: Int?,
    val overview: String?,
    // 0–100 as the API gives it.
    val rating: Int?,
    val runtimeMinutes: Int?,
    val seasonCount: Int?,
    val episodeCount: Int?,
    val genres: List<NewsGenre>,
    val posterUrl: String?,
    val backdropUrl: String?,
)

@Serializable
data class NewsGenre(val id: String, val name: String)

// One service on which a show became new; a show new on two services has two.
@Entity(
    tableName = "news_offer",
    primaryKeys = ["showId", "serviceId"],
    foreignKeys = [
        ForeignKey(
            entity = NewsShowEntity::class,
            parentColumns = ["id"],
            childColumns = ["showId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("showId")],
)
data class NewsOfferEntity(
    val showId: String,
    val serviceId: String,
    val serviceName: String,
    val link: String?,
    val addedAt: Long,
)

// How far each service's news is known: up to coveredUntil, from a fetch that ended then.
@Entity(tableName = "news_coverage")
data class NewsCoverageEntity(
    @PrimaryKey val serviceId: String,
    val coveredUntil: Long,
)

// The country whose catalogues the cache holds, in its one row; another country starts from nothing.
@Entity(tableName = "news_catalog")
data class NewsCatalogEntity(@PrimaryKey val id: Int = CATALOG_ROW, val country: String)

internal const val CATALOG_ROW = 0

// A title hidden from the News row and Discover. It goes with its show when the cache drops it.
@Entity(tableName = "news_hidden")
data class NewsHiddenEntity(@PrimaryKey val showId: String)

data class NewsShowWithOffers(
    @Embedded val show: NewsShowEntity,
    @Relation(parentColumn = "id", entityColumn = "showId") val offers: List<NewsOfferEntity>,
)

@Suppress("TooManyFunctions") // one statement per method is all Room runs
@Dao
interface NewsDao {
    @Transaction
    @Query("SELECT * FROM news_show")
    fun observe(): Flow<List<NewsShowWithOffers>>

    @Query("DELETE FROM news_hidden WHERE showId NOT IN (SELECT id FROM news_show)")
    suspend fun deleteHiddenWithoutShows()

    @Query("SELECT * FROM news_coverage")
    suspend fun coverage(): List<NewsCoverageEntity>

    @Query("SELECT country FROM news_catalog WHERE id = $CATALOG_ROW")
    suspend fun catalogCountry(): String?

    @Query("SELECT country FROM news_catalog WHERE id = $CATALOG_ROW")
    fun observeCatalogCountry(): Flow<String?>

    @Upsert
    suspend fun upsertShows(shows: List<NewsShowEntity>)

    @Upsert
    suspend fun upsertOffers(offers: List<NewsOfferEntity>)

    @Upsert
    suspend fun upsertCoverage(coverage: List<NewsCoverageEntity>)

    @Query("DELETE FROM news_offer WHERE addedAt < :before")
    suspend fun deleteOffersBefore(before: Long)

    @Query("DELETE FROM news_show WHERE id NOT IN (SELECT showId FROM news_offer)")
    suspend fun deleteShowsWithoutOffers()

    @Query("DELETE FROM news_offer")
    suspend fun deleteAllOffers()

    @Query("DELETE FROM news_show")
    suspend fun deleteAllShows()

    @Query("DELETE FROM news_coverage")
    suspend fun deleteAllCoverage()

    @Upsert
    suspend fun upsertCatalog(catalog: NewsCatalogEntity)

    // The titles hidden stay: they go with their shows only when a refresh stores without them.
    @Transaction
    suspend fun switchCountry(country: String) {
        deleteAllOffers()
        deleteAllShows()
        deleteAllCoverage()
        upsertCatalog(NewsCatalogEntity(country = country))
    }

    // One write per refresh, so a reader never sees half of one.
    @Transaction
    suspend fun store(fetched: List<FetchedShow>, coverage: List<NewsCoverageEntity>, evictBefore: Long) {
        upsertShows(fetched.map { it.show })
        upsertOffers(fetched.flatMap { it.offers })
        upsertCoverage(coverage)
        deleteOffersBefore(evictBefore)
        deleteShowsWithoutOffers()
        deleteHiddenWithoutShows()
    }
}

@Dao
interface NewsHiddenDao {
    @Query("SELECT showId FROM news_hidden")
    fun observe(): Flow<List<String>>

    @Upsert
    suspend fun hide(hidden: NewsHiddenEntity)
}

class NewsConverters {
    @TypeConverter
    fun genresToText(genres: List<NewsGenre>): String = json.encodeToString(genres)

    @TypeConverter
    fun textToGenres(text: String): List<NewsGenre> = runCatching { json.decodeFromString<List<NewsGenre>>(text) }
        .getOrDefault(emptyList())

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}

// A schema change starts empty: the next refresh refills the cache. The hidden titles go with it,
// a month of them at most, since they last only as long as their shows stay in the cache.
@Database(
    entities = [
        NewsShowEntity::class,
        NewsOfferEntity::class,
        NewsCoverageEntity::class,
        NewsHiddenEntity::class,
        NewsCatalogEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
@TypeConverters(NewsConverters::class)
abstract class NewsDatabase : RoomDatabase() {
    abstract fun news(): NewsDao

    abstract fun hidden(): NewsHiddenDao

    companion object {
        const val NAME = "news.db"
    }
}
