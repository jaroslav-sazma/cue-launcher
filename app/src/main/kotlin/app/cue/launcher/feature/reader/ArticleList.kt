package app.cue.launcher.feature.reader

import androidx.compose.runtime.Immutable
import app.cue.launcher.data.reader.ArticleSource
import app.cue.launcher.data.reader.db.ArticleKey
import app.cue.launcher.data.reader.db.ArticleRow
import app.cue.launcher.data.reader.db.FeedEntity
import app.cue.launcher.data.reader.db.PrefsEntity
import app.cue.launcher.data.reader.db.SortOrder
import app.cue.launcher.data.reader.db.StatusFilter
import app.cue.launcher.data.reader.db.TabEntity
import app.cue.launcher.data.reader.load.ReaderClock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger

@Immutable
data class ArticleCardUi(
    val id: Long,
    val title: String,
    val summary: String?,
    val imageUrl: String?,
    val link: String?,
    val feedId: Long?,
    val source: String,
    val monogram: String,
    // Null when only the day is known.
    val time: LocalTime?,
    val read: Boolean,
    val bigImageUrl: String? = null,
    val measure: Boolean = false,
)

@Immutable
data class ArticleListUi(
    val prefs: PrefsEntity,
    val layout: ArticleLayout,
    val cards: Map<Long, ArticleCardUi>,
    val complete: Boolean,
    val loaded: Boolean,
    val hasSources: Boolean,
    val hasUnread: Boolean,
) {

    val ids: LongArray get() = layout.ids

    val key: ListKey get() = ListKey.of(prefs)

    // What was read goes by when it was read, whatever the sort.
    val newestFirst: Boolean get() = isArchive(prefs) || prefs.sortOrder == SortOrder.NEWEST_FIRST

    // The same list with the cards the next one brings, which waits for it to rest.
    fun withCards(next: ArticleListUi): ArticleListUi = copy(cards = cards + next.cards)

    fun headerOnly(): ArticleListUi = EMPTY.copy(prefs = prefs, hasSources = hasSources)

    companion object {
        val EMPTY = ArticleListUi(
            prefs = PrefsEntity(),
            layout = ArticleLayout.EMPTY,
            cards = emptyMap(),
            complete = false,
            loaded = false,
            hasSources = false,
            hasUnread = false,
        )
    }
}

@Immutable
data class SourceLabel(val name: String, val host: String) {

    val monogram: String get() = host.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?"

    companion object {
        fun of(feed: FeedEntity): SourceLabel = of(LabelParts(feed))

        fun of(parts: LabelParts): SourceLabel {
            val host = hostOf(parts.siteUrl) ?: hostOf(parts.url) ?: parts.url
            return SourceLabel(parts.name ?: parts.title ?: host, host)
        }

        fun of(tab: TabEntity): SourceLabel {
            val host = hostOf(tab.url) ?: tab.url
            return SourceLabel(tab.title ?: host, host)
        }

        fun hostOf(url: String?): String? =
            url?.let { PlainHost.of(it) ?: it.toHttpUrlOrNull()?.host }?.removePrefix("www.")
    }
}

// Stored addresses are canonical already, and parsing three hundred of them with OkHttp shows in a cold
// start. An address whose host is plain lowercase ASCII labels is read here, exactly as OkHttp reads it;
// anything else (a port, user info, an IP address, punycode, any other character) is left to OkHttp.
object PlainHost {

    private const val MAX_HOST = 253

    private const val MAX_LABEL = 63

    fun of(url: String): String? {
        val start = when {
            url.startsWith("https://") -> "https://".length
            url.startsWith("http://") -> "http://".length
            else -> return null
        }
        val end = url.indexOfAny(AUTHORITY_ENDS, start).takeIf { it >= 0 } ?: url.length
        return url.substring(start, end).takeIf(::plain)
    }

    private fun plain(host: String): Boolean {
        if (host.length !in 1..MAX_HOST || "xn--" in host) return false
        val labels = host.split('.')
        return labels.all(::plainLabel) && labels.last().any { it in 'a'..'z' }
    }

    private val AUTHORITY_ENDS = charArrayOf('/', '?', '#')

    private fun plainLabel(label: String): Boolean =
        label.length in 1..MAX_LABEL && !label.startsWith('-') && !label.endsWith('-') &&
            label.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }
}

private fun isArchive(prefs: PrefsEntity): Boolean = ArticlesView.of(prefs).isArchive

fun cardOf(row: ArticleRow, sources: Map<Long, SourceLabel>, zone: ZoneId, archive: Boolean = false): ArticleCardUi {
    val label = row.feedId?.let(sources::get)
    return ArticleCardUi(
        id = row.id,
        title = row.title,
        summary = row.summary,
        imageUrl = row.imageUrl,
        link = row.url?.toHttpUrlOrNull()?.toString(),
        feedId = row.feedId,
        source = label?.name.orEmpty(),
        monogram = label?.monogram ?: "?",
        time = row.readAt?.takeIf { archive }?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalTime() }
            ?: publishedTime(row.publishedAt, zone),
        read = row.readAt != null,
        bigImageUrl = if (row.bigImage) row.bigImageUrl ?: row.imageUrl else null,
        measure = row.measure,
    )
}

// Whole chunks around what is on screen, so a scroll of a card or two reads nothing.
object ArticleWindow {

    const val CHUNK = 40

    const val MARGIN = 20

    val FIRST: IntRange = 0 until 2 * CHUNK

    fun around(first: Int, last: Int): IntRange {
        val start = (first - MARGIN).coerceAtLeast(0) / CHUNK * CHUNK
        val end = ((last + MARGIN).coerceAtLeast(0) / CHUNK + 1) * CHUNK
        return start until end
    }
}

// Room answers every write with every source again, so a load of three hundred feeds would draw them
// three hundred times. While the state says busy, the latest value goes at most once per period, the
// first one at once, and the end of the busy spell lets the waiting one through at once.
fun <T, S> Flow<T>.batchedWhile(state: StateFlow<S>, busy: (S) -> Boolean, periodMillis: Long): Flow<T> =
    conflate().transform { value ->
        emit(value)
        if (busy(state.value)) withTimeoutOrNull(periodMillis) { state.first { !busy(it) } }
    }

class ArticleListModel(
    private val source: ArticleSource,
    private val sourceItems: Flow<List<SourceItem>?>,
    private val clock: ReaderClock,
    scope: CoroutineScope,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    private val window = MutableStateFlow(ArticleWindow.FIRST)

    @Volatile
    private var last: ArticleListUi? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    val ui: StateFlow<ArticleListUi> = source.prefs.distinctUntilChanged()
        .flatMapLatest(::listFor)
        .onEach { last = it }
        .flowOn(dispatcher)
        .stateIn(scope, SharingStarted.WhileSubscribed(), ArticleListUi.EMPTY)

    fun show(first: Int, last: Int) {
        window.value = ArticleWindow.around(first, last)
    }

    private fun listFor(prefs: PrefsEntity): Flow<ArticleListUi> = flow {
        coroutineScope { emitAll(listIn(this, prefs)) }
    }

    // The keys, the labels and the first screen are read at once, each held by the list's scope, so the
    // whole list does not wait for the first screen to be drawn before its keys are asked for.
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun listIn(scope: CoroutineScope, prefs: PrefsEntity): Flow<ArticleListUi> = flow {
        val ticks = AtomicInteger()
        val keys = source.keys(prefs)
            .map { Ticked(ticks.incrementAndGet(), it) }
            .stateIn(scope, SharingStarted.Eagerly, null)
        // A return to the same list keeps what it showed rather than shrinking to the first screen.
        val first = if (last?.takeIf { it.prefs == prefs && it.complete } == null) {
            // Trap: the window is still where the old list was scrolled to, so the new list's first
            // cards would give way to placeholders until the screen asks for its own window.
            window.value = ArticleWindow.FIRST
            scope.async { source.firstScreen(prefs, FIRST_SCREEN) to unreadIn(prefs) }
        } else {
            null
        }
        val labels = sourceItems.filterNotNull()
            .map { items -> items.associate { it.feedId to it.label } }
            .stateIn(scope)
        first?.await()?.let { (rows, hasUnread) -> emit(firstScreenOf(prefs, rows, labels.value, hasUnread)) }
        val cache = RowCache()
        emitAll(
            combine(keys.filterNotNull(), window, labels, ::Inputs).mapLatest { build(prefs, it, cache) },
        )
    }

    private fun firstScreenOf(
        prefs: PrefsEntity,
        rows: List<ArticleRow>,
        sources: Map<Long, SourceLabel>,
        hasUnread: Boolean,
    ): ArticleListUi {
        val zone = clock.zone()
        val archive = isArchive(prefs)
        val keys = rows.map {
            ArticleKey(
                id = it.id,
                time = it.readAt?.takeIf { archive } ?: it.publishedAt,
                read = it.readAt != null,
                hasImage = it.imageUrl != null,
                bigImage = it.bigImage,
            )
        }
        return ArticleListUi(
            prefs = prefs,
            layout = ArticleLayout.of(keys, clock.now(), zone, archive),
            cards = rows.associate { it.id to cardOf(it, sources, zone, archive) },
            complete = false,
            loaded = true,
            hasSources = sources.isNotEmpty(),
            hasUnread = hasUnread,
        )
    }

    private suspend fun build(prefs: PrefsEntity, inputs: Inputs, cache: RowCache): ArticleListUi {
        val archive = isArchive(prefs)
        // Any write may have changed what a card shows, its read state above all.
        if (inputs.keys.tick != cache.tick) {
            cache.rows.clear()
            cache.hasUnread = unreadIn(prefs)
            cache.layout = ArticleLayout.of(inputs.keys.keys, clock.now(), clock.zone(), archive)
            cache.tick = inputs.keys.tick
        }
        val layout = cache.layout
        val ids = layout.ids
        val from = inputs.window.first.coerceAtMost(ids.size)
        val wanted = ids.asList().subList(from, (inputs.window.last + 1).coerceIn(from, ids.size))
        val missing = wanted.filterNot(cache.rows::containsKey)
        if (missing.isNotEmpty()) source.rows(missing).forEach { cache.rows[it.id] = it }
        cache.rows.keys.retainAll(wanted.toSet())
        val zone = clock.zone()
        val cards = wanted.mapNotNull(cache.rows::get).associate { it.id to cardOf(it, inputs.labels, zone, archive) }
        return ArticleListUi(
            prefs = prefs,
            layout = layout,
            cards = cards,
            complete = true,
            loaded = true,
            hasSources = inputs.labels.isNotEmpty(),
            hasUnread = cache.hasUnread,
        )
    }

    private suspend fun unreadIn(prefs: PrefsEntity): Boolean =
        prefs.statusFilter == StatusFilter.UNREAD && source.hasUnread(prefs.sourceFeedId)

    private class Ticked(val tick: Int, val keys: List<ArticleKey>)

    private class Inputs(val keys: Ticked, val window: IntRange, val labels: Map<Long, SourceLabel>)

    private class RowCache {
        var tick = -1
        var hasUnread = false
        var layout = ArticleLayout.EMPTY
        val rows = HashMap<Long, ArticleRow>()
    }

    companion object {

        const val FIRST_SCREEN = 12

        const val BATCH_MILLIS = 250L
    }
}
