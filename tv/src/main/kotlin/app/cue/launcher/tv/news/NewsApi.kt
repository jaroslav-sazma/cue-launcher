package app.cue.launcher.tv.news

import app.cue.launcher.tv.settings.normalizedNewsKey
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentLength
import io.ktor.utils.io.readBuffer
import kotlinx.io.readByteArray
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException

// The /changes endpoint of the Streaming Availability API, as documented on
// docs.movieofthenight.com: 25 changes a page, the shows they touch in a map beside them.
@Serializable
data class ChangesPage(
    val changes: List<ChangeDto> = emptyList(),
    val shows: Map<String, ShowDto> = emptyMap(),
    val hasMore: Boolean = false,
    val nextCursor: String? = null,
)

@Serializable
data class ChangeDto(
    val changeType: String? = null,
    val itemType: String? = null,
    val showId: String? = null,
    val showType: String? = null,
    val service: ServiceDto? = null,
    val streamingOptionType: String? = null,
    val timestamp: Long? = null,
    val link: String? = null,
)

@Serializable
data class ServiceDto(val id: String = "", val name: String? = null)

@Serializable
data class GenreDto(val id: String = "", val name: String = "")

@Serializable
data class ShowDto(
    val id: String = "",
    val title: String = "",
    val showType: String? = null,
    val overview: String? = null,
    val releaseYear: Int? = null,
    val firstAirYear: Int? = null,
    val genres: List<GenreDto> = emptyList(),
    val rating: Int? = null,
    val runtime: Int? = null,
    val seasonCount: Int? = null,
    val episodeCount: Int? = null,
    val imageSet: ImageSetDto? = null,
    val streamingOptions: Map<String, List<StreamingOptionDto>> = emptyMap(),
)

// Each image is a map of width keys ("w240", "w1080") to URLs; which widths come is not fixed.
@Serializable
data class ImageSetDto(
    val verticalPoster: Map<String, String>? = null,
    val horizontalBackdrop: Map<String, String>? = null,
    val horizontalPoster: Map<String, String>? = null,
)

@Serializable
data class StreamingOptionDto(
    val service: ServiceDto? = null,
    val type: String? = null,
    val link: String? = null,
    val availableSince: Long? = null,
)

data class ChangesQuery(
    val country: String,
    val catalogs: List<String>,
    val fromSeconds: Long,
    val language: String,
    val cursor: String? = null,
)

class NewsApiException(val kind: Kind, message: String, cause: Throwable? = null) : IOException(message, cause) {
    enum class Kind {
        // 401 or 403: the key is wrong or no longer subscribed.
        KeyRejected,

        // 429: the month's quota is spent; trying again today would not help.
        QuotaExceeded,

        // 400: the request names a catalogue or a country the API no longer offers.
        Refused,

        // Anything worth trying again later: the network, a 5xx, a body that did not parse.
        Transient,
    }
}

// The API is sold in two places, each with its own host and header (docs.movieofthenight.com,
// Authentication). A key from Movie of the Night's own Developers Platform carries its prefix; any
// other key is taken for a RapidAPI one.
enum class NewsProvider(val baseUrl: String) {
    MovieOfTheNight("https://api.movieofthenight.com/v4"),
    RapidApi("https://streaming-availability.p.rapidapi.com"),
    ;

    companion object {
        fun of(key: String): NewsProvider = if (key.startsWith(DIRECT_KEY_PREFIX)) MovieOfTheNight else RapidApi

        private const val DIRECT_KEY_PREFIX = "motn-key-"
    }
}

// baseUrlOverride is the debug build's mock server; it stands in for either provider's host.
class NewsApi(private val client: HttpClient, private val baseUrlOverride: String? = null) {

    suspend fun changes(query: ChangesQuery, key: String): ChangesPage = decode(
        get("changes", key) {
            parameter("country", query.country)
            parameter("change_type", "new")
            parameter("item_type", "show")
            parameter("catalogs", query.catalogs.joinToString(","))
            parameter("from", query.fromSeconds)
            parameter("order_direction", "desc")
            parameter("output_language", query.language)
            query.cursor?.let { parameter("cursor", it) }
        },
    )

    // Every country the API covers with the services it has there; one request, made once per key.
    suspend fun countries(key: String): Map<String, CountryDto> = decode(get("countries", key) {})

    // The body is streamed, not saved, so that the cap holds before it is all in memory.
    private suspend fun get(path: String, key: String, parameters: HttpRequestBuilder.() -> Unit): String {
        // Trap: OkHttp refuses a header value it cannot carry only once the request is sent, with a
        // message that quotes the key, so a key no header can carry is turned down before that.
        if (normalizedNewsKey(key) != key) {
            throw NewsApiException(NewsApiException.Kind.KeyRejected, "The key cannot be sent")
        }
        val provider = NewsProvider.of(key)
        val baseUrl = baseUrlOverride ?: provider.baseUrl
        val statement = client.prepareGet("${baseUrl.trimEnd('/')}/$path") {
            when (provider) {
                NewsProvider.MovieOfTheNight -> header(DIRECT_KEY_HEADER, key)
                NewsProvider.RapidApi -> {
                    header(RAPIDAPI_KEY_HEADER, key)
                    header(RAPIDAPI_HOST_HEADER, RAPIDAPI_HOST)
                }
            }
            parameters()
        }
        return try {
            statement.execute { response -> cappedBody(checked(response)) }
        } catch (failure: IOException) {
            throw failure as? NewsApiException
                ?: NewsApiException(NewsApiException.Kind.Transient, "No answer from the API", failure)
        }
    }

    private fun checked(response: HttpResponse): HttpResponse {
        val failed = when {
            response.status == HttpStatusCode.Unauthorized || response.status == HttpStatusCode.Forbidden ->
                NewsApiException.Kind.KeyRejected
            response.status == HttpStatusCode.TooManyRequests -> NewsApiException.Kind.QuotaExceeded
            response.status == HttpStatusCode.BadRequest -> NewsApiException.Kind.Refused
            response.status.value !in HTTP_OK_RANGE -> NewsApiException.Kind.Transient
            else -> null
        }
        if (failed != null) throw NewsApiException(failed, "HTTP ${response.status.value}")
        return response
    }

    // A body past the cap is as transient as a 5xx. One cut off as it comes in may also arrive short,
    // without a failure, and is then turned down by decode.
    private suspend fun cappedBody(response: HttpResponse): String {
        val declared = response.contentLength() ?: 0
        val bytes = if (declared > MAX_BODY_BYTES) null else try {
            response.bodyAsChannel().readBuffer(MAX_BODY_BYTES + 1).readByteArray()
        } catch (failure: IOException) {
            throw NewsApiException(NewsApiException.Kind.Transient, "Body cut off", failure)
        }
        if (bytes == null || bytes.size > MAX_BODY_BYTES) {
            throw NewsApiException(NewsApiException.Kind.Transient, "Body over $MAX_BODY_BYTES bytes")
        }
        return bytes.decodeToString()
    }

    // A gateway's HTML is as transient as a 5xx.
    private inline fun <reified T> decode(body: String): T = try {
        json.decodeFromString<T>(body)
    } catch (failure: IllegalArgumentException) {
        throw NewsApiException(NewsApiException.Kind.Transient, "Unreadable body", failure)
    }

    companion object {
        const val RAPIDAPI_HOST = "streaming-availability.p.rapidapi.com"
        const val MAX_BODY_BYTES = 4L * 1024 * 1024

        private const val DIRECT_KEY_HEADER = "X-API-Key"
        private const val RAPIDAPI_KEY_HEADER = "X-RapidAPI-Key"
        private const val RAPIDAPI_HOST_HEADER = "X-RapidAPI-Host"
        private val HTTP_OK_RANGE = 200..299

        val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            explicitNulls = false
        }
    }
}
