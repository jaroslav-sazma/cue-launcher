package app.cue.launcher.tv.home

import android.database.SQLException
import android.util.Log
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cue.launcher.tv.R
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.apps.TvApp
import app.cue.launcher.tv.continuewatching.TextResources
import app.cue.launcher.tv.news.CatalogCountry
import app.cue.launcher.tv.news.NewsDatabase
import app.cue.launcher.tv.news.cacheShownFor
import app.cue.launcher.tv.news.catchUpDue
import app.cue.launcher.tv.news.NewsItem
import app.cue.launcher.tv.news.genreNamer
import app.cue.launcher.tv.news.installedServices
import app.cue.launcher.tv.news.newsItemsOf
import app.cue.launcher.tv.settings.NewsKeyStatus
import app.cue.launcher.tv.settings.Stored
import app.cue.launcher.tv.settings.stored
import app.cue.launcher.tv.system.isKidProfile
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext

// The detail Home shows above its News row while focus is in it, faded in as the rows rise and kept
// while it fades out again (01-UX-CHOVANI.md §5.4). On the row's filter card, and while its panel is
// open, it speaks of the filter instead, with no description to wait for.
@Composable
internal fun HomeNewsDetail(
    state: TvHomeState,
    focus: NewsFocus,
    lift: () -> Float,
    text: TextResources,
    modifier: Modifier = Modifier,
) {
    val live = state.filters.panel?.row == FilterRow.News
    val filter = rowFilterHeroOf(state, FilterRow.News, text)
        ?.takeIf { state.page == TvPage.Home && state.newsMode }
        ?.let { withHeaderHints(state, filterDetailOf(it, live), text) }
    // Discover has its own detail: the page is asked first, so a step there does not recompose this.
    val content = filter ?: (if (state.page == TvPage.Home) focus.item else null)
        ?.let { detailContentOf(state, it, text, onHome = true) }
    var last by remember { mutableStateOf(content) }
    if (content != null) last = content
    val shown = last ?: return
    if (state.page != TvPage.Home) return
    NewsDetail(
        content = shown,
        revealed = filter != null || focus.revealed && content != null,
        modifier = modifier
            .graphicsLayer { alpha = lift() }
            .padding(top = TvTokens.Layout.HeroNews.top),
    )
}

// The panel's line about the live row fills the room a title's description has, so the hints stay
// put above the row and nothing floats in between.
private fun filterDetailOf(hero: HeroContent, live: Boolean): NewsDetailContent = NewsDetailContent(
    key = FILTER_KEY,
    kicker = hero.kicker,
    title = hero.title,
    meta = if (live) emptyList() else hero.meta,
    rating = null,
    description = if (live) hero.meta.joinToString() else null,
    hints = hero.hints,
)

// Whether the News row's filter, not a title, is what the detail is about.
internal fun TvHomeState.newsFilterShown(): Boolean = filters.panel?.row == FilterRow.News || news.filterFocused

// What Discover's detail shows, handed into the page so it crossfades with it.
@Stable
internal class DiscoverDetail(val focus: NewsFocus, val text: TextResources)

// The card the detail is about — Home's News row while focus is in it, Discover's active row there —
// and whether the dwell on it has run out, which brings its description and its backdrop. Read
// where they are shown: the card changes on every step of a row, and only the detail follows it.
@Stable
internal class NewsFocus(private val state: TvHomeState, private val dwell: NewsDwell) {
    val item: NewsItem?
        get() = when {
            state.newsMode -> state.news.rememberedItem?.takeUnless { state.newsFilterShown() }
            state.page == TvPage.Discover -> state.discover.activeItem
            else -> null
        }

    val revealed: Boolean get() = dwell.revealedFor(item?.key)

    val backdrop: BackdropImage?
        get() {
            val shown = item ?: return null
            return shown.backdropUrl?.takeIf { dwell.revealedFor(shown.key) }?.let(BackdropImage::News)
        }
}

@Composable
internal fun rememberNewsFocus(state: TvHomeState): NewsFocus {
    val dwell = remember { NewsDwell() }
    val focus = remember(state, dwell) { NewsFocus(state, dwell) }
    LaunchedEffect(focus) {
        snapshotFlow { focus.item?.key }.collectLatest { key ->
            dwell.follow(key)
            if (key != null) {
                delay(TvTokens.Behavior.DWELL_MS)
                dwell.elapsed(key)
            }
        }
    }
    return focus
}

// While focus is in the header the detail stays on its anchor; only its hints speak of the header
// item, as the hero's do (01-UX-CHOVANI.md §4).
@Composable
internal fun detailContentOf(
    state: TvHomeState,
    item: NewsItem,
    text: TextResources,
    onHome: Boolean,
): NewsDetailContent {
    val now = NewsNow(state.newsNow, ZoneId.systemDefault(), LocalConfiguration.current.locales[0])
    val content = remember(item, now, onHome) { newsDetailOf(item, now, text, onHome) }
    return withHeaderHints(state, content, text)
}

private fun withHeaderHints(state: TvHomeState, content: NewsDetailContent, text: TextResources): NewsDetailContent {
    val headerItem = state.header.item
    return when {
        !state.inHeader || headerItem == null -> content
        state.panel != null -> content.copy(hints = emptyList())
        else -> content.copy(hints = headerHintsOf(headerItem, state.page, text))
    }
}

@Composable
internal fun newsRowTitle(genres: NewsGenres): String {
    val genre = genres.applied?.let { id -> genres.choices.firstOrNull { it.id == id }?.name }
    return if (genre == null) {
        stringResource(R.string.tv_news_row_title)
    } else {
        stringResource(R.string.tv_news_row_title_genre, genre)
    }
}

// How far Home's rows rise for the detail: the News row from below the dock to under the detail.
internal val newsRowsLift = TvTokens.NewsRow.topCompact - TvTokens.Layout.HeroNews.rowTop

// The News row's data, the job that fills it, the hidden titles and the genres it is filtered by. The
// cache is read only while the screen is started and a usable key exists, and shown only while it is
// for the catalogue country that applies; the job is scheduled while a usable key exists and dropped
// with it, and over a cache never filled for that country it is asked to run at once (shouldCatchUp).
@Composable
internal fun NewsEffects(state: TvHomeState, services: TvHomeServices, apps: List<TvApp>?) {
    val context = LocalContext.current
    val settings = services.settings
    val scheduler = services.newsScheduler
    val database = services.newsDatabase
    // Without a usable key nothing below reads the cache, and its first query is what opens news.db.
    val usable = state.newsKeyStatus == NewsKeyStatus.Usable
    val cached by remember(database, usable) { if (usable) database.news().observe() else flowOf(emptyList()) }
        .collectAsStateWithLifecycle(emptyList())
    // Unread until news.db answers, so a hidden title never shows for a frame; Unread without a key as
    // well, so the state a new flow starts from after the key turns usable is never an old read.
    val hidden by remember(database, usable) {
        if (usable) database.hidden().observe().stored() else flowOf(Stored.Unread)
    }.collectAsStateWithLifecycle(Stored.Unread)
    val cacheCountry by remember(database, usable) {
        if (usable) database.news().observeCatalogCountry().stored() else flowOf(Stored.Unread)
    }.collectAsStateWithLifecycle(Stored.Unread)
    // Unread until the store answers, so the row never shows a frame under the default genre first.
    val stored by remember(settings) { settings.newsGenre.stored() }.collectAsStateWithLifecycle(Stored.Unread)
    val choice by remember(settings) { settings.newsFilter.stored() }.collectAsStateWithLifecycle(Stored.Unread)
    val kid = remember(context) { context.isKidProfile() }
    LifecycleStartEffect(state) {
        state.newsNow = System.currentTimeMillis()
        onStopOrDispose { }
    }
    val catalog = rememberNewsCatalog(settings, startedAt = state.newsNow)
    LaunchedEffect(catalog) { state.newsCatalog = catalog }
    val status = state.newsKeyStatus
    val now = state.newsNow
    val country = catalog?.resolution
    val cacheShown = cacheShownFor(country, cacheCountry)
    val services = remember(apps) { installedServices(apps.orEmpty().mapTo(HashSet()) { it.packageName }) }
    val resources = LocalResources.current
    // Off the main thread: the cache may hold a month of every service, and every start re-reads it.
    val all by produceState(emptyList<NewsItem>(), cached, services, now, status, resources, cacheShown) {
        value = if (status == NewsKeyStatus.Usable && cacheShown) {
            withContext(Dispatchers.Default) { newsItemsOf(cached, services, now, genreNamer(resources)) }
        } else {
            emptyList()
        }
    }
    val sceneGenre = state.sceneNewsGenre
    LaunchedEffect(all, stored, kid, hidden, sceneGenre, usable) {
        val read = if (usable) hidden as? Stored.Read else Stored.Read(emptyList())
        read?.let { newsInputOf(all, stored, kid, it.value, sceneGenre) }?.let(state::acceptNews)
    }
    LaunchedEffect(choice) { (choice as? Stored.Read)?.let { state.syncNewsChoice(it.value) } }
    // Off the main thread: the first use of WorkManager in a process sets it up, its database with it,
    // and on a cold start that would compete with the first frames.
    LaunchedEffect(status, country, cacheCountry) {
        withContext(Dispatchers.Default) {
            when (status) {
                NewsKeyStatus.Usable -> {
                    scheduler.ensureDaily()
                    catchUpDue(country, cacheCountry) { neverFetched(database) }?.let { scheduler.catchUp(it) }
                }
                NewsKeyStatus.Rejected, NewsKeyStatus.Unreadable -> scheduler.cancel()
                NewsKeyStatus.Unset, null -> Unit
            }
        }
    }
}

internal fun newsInputOf(
    items: List<NewsItem>,
    genre: Stored<String?>,
    kid: Boolean,
    hidden: List<String>,
    sceneGenre: String? = null,
): NewsInput? = (genre as? Stored.Read)?.let { NewsInput(items, it.value, kid, hidden.toSet(), sceneGenre) }

// Coverage is written with every fetch, shows or none. A store that cannot be read counts as filled,
// so a broken database never keeps asking for refreshes.
private suspend fun neverFetched(database: NewsDatabase): Boolean = try {
    database.news().coverage().isEmpty()
} catch (failure: SQLException) {
    Log.w(TAG, "The News cache could not be read (${failure.javaClass.simpleName})")
    false
}

private const val TAG = "CueTvNews"
