package app.cue.launcher.feature.reader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import app.cue.launcher.R
import app.cue.launcher.data.reader.ReaderAddressProblem
import app.cue.launcher.data.reader.db.FeedEntity
import app.cue.launcher.data.reader.db.FeedStatus
import app.cue.launcher.data.reader.net.FetchError
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Immutable
sealed interface SourceStatus {

    data object New : SourceStatus

    data class Loaded(val age: ArticleAge) : SourceStatus

    data object Partial : SourceStatus

    data object Gone : SourceStatus

    // 429 or 503 with Retry-After: the feed is left alone until then, even by a pull.
    data class Waiting(val until: LocalTime) : SourceStatus

    data class Failed(val error: FetchError, val code: Int?) : SourceStatus

    // Only what needs the user's eye takes the error colour: a part loaded and the server's pause are not.
    val isError: Boolean get() = this is Gone || this is Failed

    // The row itself tells only what did not go as it should; the rest waits in the row's menu.
    val isProblem: Boolean get() = isError || this is Partial || this is Waiting

    companion object {
        fun of(feed: FeedEntity, now: Long, zone: ZoneId): SourceStatus = when {
            feed.gone -> Gone
            feed.status == FeedStatus.ERROR && (feed.retryNotBefore ?: 0) > now ->
                Waiting(Instant.ofEpochMilli(feed.retryNotBefore ?: now).atZone(zone).toLocalTime())
            feed.status == FeedStatus.ERROR -> Failed(feed.error ?: FetchError.NETWORK, feed.httpStatus)
            feed.status == FeedStatus.PARTIAL -> Partial
            feed.status == FeedStatus.OK -> Loaded(ArticleAge.of(feed.lastSuccessAt ?: now, now, zone))
            else -> New
        }
    }
}

// Secure is the usual case, so only http keeps its scheme in sight.
object SourceAddress {

    fun shown(url: String): String {
        val rest = url.removePrefix(SECURE)
        val host = rest.indexOf(SEPARATOR).let { if (it < 0) 0 else it + SEPARATOR.length }
        val path = rest.indexOf('/', host)
        return if (path >= 0 && path == rest.length - 1) rest.dropLast(1) else rest
    }

    private const val SECURE = "https://"

    private const val SEPARATOR = "://"
}

@Composable
internal fun sourceStatusText(status: SourceStatus): String = when (status) {
    SourceStatus.New -> stringResource(R.string.reader_source_new)
    is SourceStatus.Loaded -> stringResource(R.string.reader_source_loaded, ageText(status.age))
    SourceStatus.Partial -> stringResource(R.string.reader_source_partial)
    SourceStatus.Gone -> stringResource(R.string.reader_source_gone)
    is SourceStatus.Waiting -> {
        val locale = LocalConfiguration.current.locales[0]
        val time = status.until.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
        stringResource(R.string.reader_source_waiting, time)
    }
    is SourceStatus.Failed -> fetchErrorText(status.error, status.code)
}

@Composable
internal fun fetchErrorText(error: FetchError, code: Int?): String = when (error) {
    FetchError.UNREACHABLE -> stringResource(R.string.reader_error_unreachable)
    FetchError.TIMEOUT -> stringResource(R.string.reader_error_timeout)
    FetchError.PRIVATE_ADDRESS -> stringResource(R.string.reader_error_private)
    FetchError.INSECURE -> stringResource(R.string.reader_error_insecure)
    FetchError.REDIRECTS -> stringResource(R.string.reader_error_redirects)
    FetchError.TLS -> stringResource(R.string.reader_error_tls)
    FetchError.TOO_LARGE -> stringResource(R.string.reader_error_too_large)
    FetchError.NETWORK -> stringResource(R.string.reader_error_network)
    FetchError.HTTP -> code?.let { stringResource(R.string.reader_error_http_code, it) }
        ?: stringResource(R.string.reader_error_http)
    FetchError.NOT_A_FEED -> stringResource(R.string.reader_error_not_a_feed)
    FetchError.STORAGE -> stringResource(R.string.reader_error_storage)
}

@Composable
internal fun addressProblemText(problem: ReaderAddressProblem): String = when (problem) {
    ReaderAddressProblem.EMPTY -> stringResource(R.string.reader_address_empty)
    ReaderAddressProblem.TOO_LONG -> stringResource(R.string.reader_address_too_long)
    ReaderAddressProblem.SCHEME -> stringResource(R.string.reader_address_scheme)
    ReaderAddressProblem.CHARACTERS -> stringResource(R.string.reader_address_characters)
    ReaderAddressProblem.CREDENTIALS -> stringResource(R.string.reader_address_credentials)
    ReaderAddressProblem.HOST -> stringResource(R.string.reader_address_host)
    ReaderAddressProblem.PORT -> stringResource(R.string.reader_address_port)
}
