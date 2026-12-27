package app.cue.launcher.feature.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import app.cue.launcher.data.reader.ReaderAddressProblem
import app.cue.launcher.data.reader.db.PrefsEntity
import app.cue.launcher.data.reader.db.SortOrder
import app.cue.launcher.data.reader.db.StatusFilter
import app.cue.launcher.data.reader.db.TabEntity
import app.cue.launcher.data.reader.tabs.TabMove
import app.cue.launcher.data.reader.web.WebScreen
import app.cue.launcher.data.reader.feed.FeedFormat
import app.cue.launcher.data.reader.feed.ParsedFeed
import app.cue.launcher.data.reader.html.FeedLink
import app.cue.launcher.data.reader.net.FetchError
import app.cue.launcher.data.reader.net.FetchOutcome
import app.cue.launcher.data.reader.opml.OpmlSource
import app.cue.launcher.data.reader.opml.OpmlSummary
import app.cue.launcher.data.reader.sources.SourceProbe
import app.cue.launcher.designsystem.CueTheme
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.data.reader.db.ArticleKey
import com.android.tools.screenshot.PreviewTest
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset

// The pair of reader_spoken_pair, as both languages have it.
private fun TabBarUi.Companion.of(tabs: List<TabEntity>, selected: Long?): TabBarUi =
    of(tabs, selected, "%1\$s, %2\$s")

// The reader's screens from made-up articles and sources, so no publisher's text is in the repository.
// Images are drawn as the slot's plate: layoutlib loads nothing.
class ReaderPreviews {

    @PreviewTest
    @Preview(name = "articles-light", widthDp = 411, heightDp = 860)
    @Composable
    fun articlesLight() = Screen(dark = false) { Articles(ARTICLES) }

    @PreviewTest
    @Preview(name = "articles-dark-cs", widthDp = 411, heightDp = 860, locale = "cs")
    @Composable
    fun articlesDarkCzech() = Screen(dark = true) { Articles(ARTICLES) }

    @PreviewTest
    @Preview(name = "articles-source-selected", widthDp = 411, heightDp = 600)
    @Composable
    fun articlesSourceSelected() = Screen(dark = false) { Articles(ARTICLES.copy(prefs = PrefsEntity(sourceFeedId = 2))) }

    @PreviewTest
    @Preview(name = "articles-read-today-dark-cs", widthDp = 411, heightDp = 600, locale = "cs")
    @Composable
    fun articlesReadToday() = Screen(dark = true) {
        Articles(ARTICLES.copy(prefs = PrefsEntity(statusFilter = StatusFilter.READ), layout = layoutOf(archive = true)))
    }

    @PreviewTest
    @Preview(name = "articles-many-sources", widthDp = 411, heightDp = 520)
    @Composable
    fun articlesManySources() = Screen(dark = false) {
        Articles(ARTICLES.copy(prefs = PrefsEntity(sourceFeedId = 15)), sources = MANY_SOURCES)
    }

    @PreviewTest
    @Preview(name = "source-picker", widthDp = 411, heightDp = 700)
    @Composable
    fun sourcePicker() = Sheet {
        SourcePickerContent(sources = MANY_SOURCES, selected = null, counts = COUNTS, onPick = {}, onClose = {})
    }

    @PreviewTest
    @Preview(name = "header-font-2-cs", widthDp = 411, heightDp = 600, fontScale = 2f, locale = "cs")
    @Composable
    fun headerLargeFont() = Screen(dark = false) { Articles(ARTICLES.copy(prefs = PrefsEntity(sourceFeedId = 1))) }

    @PreviewTest
    @Preview(name = "articles-wide", widthDp = 891, heightDp = 411)
    @Composable
    fun articlesWide() = Screen(dark = false) { Articles(ARTICLES) }

    @PreviewTest
    @Preview(name = "empty-no-sources", widthDp = 411, heightDp = 700)
    @Composable
    fun emptyNoSources() = Screen(dark = false) { Articles(ARTICLES.copy(layout = ArticleLayout.EMPTY, hasSources = false)) }

    @PreviewTest
    @Preview(name = "empty-no-sources-dark-cs", widthDp = 411, heightDp = 860, locale = "cs")
    @Composable
    fun emptyNoSourcesDarkCzech() = Screen(dark = true) {
        Articles(ARTICLES.copy(layout = ArticleLayout.EMPTY, hasSources = false))
    }

    @PreviewTest
    @Preview(name = "empty-all-read", widthDp = 411, heightDp = 700, locale = "cs")
    @Composable
    fun emptyAllRead() = Screen(dark = false) { Articles(ARTICLES.copy(layout = ArticleLayout.EMPTY)) }

    @PreviewTest
    @Preview(name = "empty-none-read-today", widthDp = 411, heightDp = 700)
    @Composable
    fun emptyNoneReadToday() = Screen(dark = true) {
        Articles(ARTICLES.copy(layout = ArticleLayout.EMPTY, prefs = PrefsEntity(statusFilter = StatusFilter.READ)))
    }

    @PreviewTest
    @Preview(name = "sources", widthDp = 411, heightDp = 860)
    @Composable
    fun sources() = Screen(dark = false) { SourcesScreen(rows = SOURCES, actions = NO_SOURCE_ACTIONS, flash = null) }

    @PreviewTest
    @Preview(name = "sources-dark-cs", widthDp = 411, heightDp = 860, locale = "cs")
    @Composable
    fun sourcesDarkCzech() = Screen(dark = true) {
        SourcesScreen(rows = SOURCES, actions = NO_SOURCE_ACTIONS, flash = null)
    }

    @PreviewTest
    @Preview(name = "sources-empty-cs", widthDp = 411, heightDp = 860, locale = "cs")
    @Composable
    fun sourcesEmpty() = Screen(dark = false) {
        SourcesScreen(rows = emptyList(), actions = NO_SOURCE_ACTIONS, flash = null)
    }

    @PreviewTest
    @Preview(name = "source-menu", widthDp = 360, heightDp = 480)
    @Composable
    fun sourceMenu() = Screen(dark = false) {
        Box(Modifier.fillMaxSize().padding(Tokens.Reader.listPadding), contentAlignment = Alignment.TopStart) {
            Column { SourceMenuGroups(SOURCES[2], index = 2, count = SOURCES.size, NO_SOURCE_ACTIONS, {}, {}) }
        }
    }

    @PreviewTest
    @Preview(name = "add-edit-empty", widthDp = 411, heightDp = 420)
    @Composable
    fun addEditEmpty() = Sheet { AddSourceContent(AddStep.Edit(), "", NO_ADD) }

    @PreviewTest
    @Preview(name = "add-edit-error", widthDp = 411, heightDp = 420)
    @Composable
    fun addEditError() = Sheet {
        AddSourceContent(AddStep.Edit(AddNotice.Error(FetchError.HTTP, 403)), "example.org", NO_ADD)
    }

    @PreviewTest
    @Preview(name = "add-problem-cs", widthDp = 411, heightDp = 420, locale = "cs")
    @Composable
    fun addProblem() = Sheet {
        AddSourceContent(AddStep.Edit(AddNotice.Problem(ReaderAddressProblem.SCHEME)), "ftp://example.org", NO_ADD)
    }

    @PreviewTest
    @Preview(name = "add-looking", widthDp = 411, heightDp = 420)
    @Composable
    fun addLooking() = Sheet { AddSourceContent(AddStep.Looking(AddStep.Edit()), "example.org", NO_ADD) }

    @PreviewTest
    @Preview(name = "add-preview", widthDp = 411, heightDp = 560)
    @Composable
    fun addPreview() = Sheet { AddSourceContent(AddStep.Preview(FEED), "example.org/feed", NO_ADD) }

    @PreviewTest
    @Preview(name = "add-choose", widthDp = 411, heightDp = 560, locale = "cs")
    @Composable
    fun addChoose() = Sheet { AddSourceContent(AddStep.Choose(PAGE), "example.org", NO_ADD) }

    @PreviewTest
    @Preview(name = "add-no-feed", widthDp = 411, heightDp = 420)
    @Composable
    fun addNoFeed() = Sheet { AddSourceContent(AddStep.NoFeed(PAGE.copy(feeds = emptyList())), "example.org", NO_ADD) }

    @PreviewTest
    @Preview(name = "article-menu", widthDp = 360, heightDp = 420)
    @Composable
    fun articleMenu() = Screen(dark = false) {
        Box(Modifier.fillMaxSize().padding(Tokens.Reader.listPadding), contentAlignment = Alignment.TopStart) {
            Column { ArticleMenuGroups(card = CARDS.getValue(2L), actions = NO_ACTIONS, onDismiss = {}) }
        }
    }

    @PreviewTest
    @Preview(name = "tab-bar", widthDp = 411, heightDp = 240)
    @Composable
    fun tabBar() = Screen(dark = false) { Bars(TabBarUi.of(TABS, selected = 1L), TabBarUi.of(TABS, selected = null)) }

    @PreviewTest
    @Preview(name = "tab-bar-dark-crowded", widthDp = 411, heightDp = 240)
    @Composable
    fun tabBarCrowded() = Screen(dark = true) { Bars(TabBarUi.of(CROWDED, selected = 12L), TabBarUi.of(TABS, 3L)) }

    @PreviewTest
    @Preview(name = "tab-menu", widthDp = 360, heightDp = 480)
    @Composable
    fun tabMenu() = Screen(dark = false) {
        val tab = TabBarUi.of(TABS, null).tabs[1]
        Box(Modifier.fillMaxSize().padding(Tokens.Reader.listPadding), contentAlignment = Alignment.TopStart) {
            Column { WebTabMenuGroups(tab = tab, actions = NO_TABS, onDismiss = {}) }
        }
    }

    @PreviewTest
    @Preview(name = "tab-menu-first-cs", widthDp = 360, heightDp = 480, locale = "cs")
    @Composable
    fun tabMenuFirst() = Screen(dark = true) {
        val tab = TabBarUi.of(TABS, null).tabs[0]
        Box(Modifier.fillMaxSize().padding(Tokens.Reader.listPadding), contentAlignment = Alignment.TopStart) {
            Column { WebTabMenuGroups(tab = tab, actions = NO_TABS, onDismiss = {}) }
        }
    }

    @PreviewTest
    @Preview(name = "articles-more-menu", widthDp = 360, heightDp = 320)
    @Composable
    fun articlesMoreMenu() = Screen(dark = false) {
        Box(Modifier.fillMaxSize().padding(Tokens.Reader.listPadding), contentAlignment = Alignment.TopEnd) {
            Column {
                ArticlesMoreGroups(
                    view = ArticlesView.UNREAD,
                    sort = SortOrder.OLDEST_FIRST,
                    hasTabs = true,
                    actions = NO_FILTERS,
                    onDismiss = {},
                )
            }
        }
    }

    @PreviewTest
    @Preview(name = "add-tab", widthDp = 411, heightDp = 360)
    @Composable
    fun addTab() = Sheet { AddTabContent("scores.example", null, {}, {}, {}, {}) }

    @PreviewTest
    @Preview(name = "add-tab-full-cs", widthDp = 411, heightDp = 360, locale = "cs")
    @Composable
    fun addTabFull() = Sheet { AddTabContent("example.org", TabNotice.Full, {}, {}, {}, {}) }

    @PreviewTest
    @Preview(name = "add-tab-problem", widthDp = 411, heightDp = 360)
    @Composable
    fun addTabProblem() = Sheet {
        AddTabContent("ftp://example.org", TabNotice.Problem(ReaderAddressProblem.SCHEME), {}, {}, {}, {})
    }

    @PreviewTest
    @Preview(name = "edit-tab", widthDp = 411, heightDp = 420)
    @Composable
    fun editTab() = Sheet {
        val tab = TabBarUi.of(TABS, null).tabs[0]
        EditTabContent(tab, "", tab.url, null, clears = true, {}, {}, {}, {})
    }

    @PreviewTest
    @Preview(name = "edit-tab-named-cs", widthDp = 411, heightDp = 420, locale = "cs")
    @Composable
    fun editTabNamed() = Sheet {
        val tab = TabBarUi.of(NAMED, null).tabs[0]
        EditTabContent(tab, tab.custom.orEmpty(), tab.url, TabNotice.Known, clears = false, {}, {}, {}, {})
    }

    @PreviewTest
    @Preview(name = "tab-bar-named", widthDp = 411, heightDp = 240)
    @Composable
    fun tabBarNamed() = Screen(dark = false) { Bars(TabBarUi.of(NAMED, selected = 1L), TabBarUi.of(NAMED, 2L)) }

    @PreviewTest
    @Preview(name = "web-offline", widthDp = 411, heightDp = 600)
    @Composable
    fun webOffline() = Screen(dark = false) { WebNotice(WebScreen.OFFLINE, onAction = {}) }

    @PreviewTest
    @Preview(name = "web-failed-cs", widthDp = 411, heightDp = 600, locale = "cs")
    @Composable
    fun webFailed() = Screen(dark = true) { WebNotice(WebScreen.FAILED, onAction = {}) }

    @PreviewTest
    @Preview(name = "web-crashed", widthDp = 411, heightDp = 600)
    @Composable
    fun webCrashed() = Screen(dark = true) { WebNotice(WebScreen.CRASHED, onAction = {}) }

    @PreviewTest
    @Preview(name = "web-insecure", widthDp = 411, heightDp = 600)
    @Composable
    fun webInsecure() = Screen(dark = false) { WebNotice(WebScreen.INSECURE, onAction = {}) }

    @PreviewTest
    @Preview(name = "web-insecure-cs", widthDp = 411, heightDp = 600, locale = "cs")
    @Composable
    fun webInsecureCzech() = Screen(dark = false) { WebNotice(WebScreen.INSECURE, onAction = {}) }

    @PreviewTest
    @Preview(name = "articles-font-2", widthDp = 411, heightDp = 860, fontScale = 2f)
    @Composable
    fun articlesLargeFont() = Screen(dark = false) { Articles(ARTICLES) }

    @PreviewTest
    @Preview(name = "articles-font-130-cs", widthDp = 411, heightDp = 860, fontScale = 1.3f, locale = "cs")
    @Composable
    fun articlesFont130() = Screen(dark = false) { Articles(ARTICLES) }

    @PreviewTest
    @Preview(name = "articles-read-dark", widthDp = 411, heightDp = 860)
    @Composable
    fun articlesReadDark() = Screen(dark = true) { Articles(ALL_READ_BUT_LAST) }

    @PreviewTest
    @Preview(name = "articles-landscape-dark-cs", widthDp = 891, heightDp = 411, locale = "cs")
    @Composable
    fun articlesLandscapeDark() = Screen(dark = true) { Articles(ARTICLES.copy(prefs = PrefsEntity(sourceFeedId = 1))) }

    @PreviewTest
    @Preview(name = "sources-font-2", widthDp = 411, heightDp = 860, fontScale = 2f)
    @Composable
    fun sourcesLargeFont() = Screen(dark = false) { SourcesScreen(rows = SOURCES, actions = NO_SOURCE_ACTIONS, flash = null) }

    @PreviewTest
    @Preview(name = "sources-long-font-130-cs", widthDp = 411, heightDp = 860, fontScale = 1.3f, locale = "cs")
    @Composable
    fun sourcesLongNames() = Screen(dark = false) {
        SourcesScreen(rows = LONG_SOURCES, actions = NO_SOURCE_ACTIONS, flash = null)
    }

    @PreviewTest
    @Preview(name = "tab-bar-font-2", widthDp = 411, heightDp = 240, fontScale = 2f)
    @Composable
    fun tabBarLargeFont() = Screen(dark = false) { Bars(TabBarUi.of(TABS, selected = 2L)) }

    @PreviewTest
    @Preview(name = "opml-summary", widthDp = 320, heightDp = 240)
    @Composable
    fun opmlSummary() = Screen(dark = false) {
        DialogText { OpmlSummaryText(OPML_SUMMARY) }
    }

    @PreviewTest
    @Preview(name = "opml-summary-dark-cs", widthDp = 320, heightDp = 240, locale = "cs")
    @Composable
    fun opmlSummaryCzech() = Screen(dark = true) {
        DialogText { OpmlSummaryText(OPML_SUMMARY) }
    }

    // A dialog's text in the dialog's own colours: layoutlib draws no dialog window.
    @Composable
    private fun DialogText(content: @Composable () -> Unit) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.padding(Tokens.Reader.listPadding)) { content() }
        }
    }

    @Composable
    private fun Bars(vararg bars: TabBarUi) {
        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly) {
            bars.forEach { ReaderTabBar(bar = it, actions = NO_TABS) }
        }
    }

    @Composable
    private fun Screen(dark: Boolean, content: @Composable () -> Unit) {
        CueTheme(wallpaperLuminance = if (dark) DARK_GROUND else LIGHT_GROUND, isDark = dark) {
            Box(modifier = Modifier.fillMaxSize().background(readerScreen)) { content() }
        }
    }

    @Composable
    private fun Sheet(content: @Composable () -> Unit) {
        CueTheme(wallpaperLuminance = LIGHT_GROUND, isDark = false) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxSize()) {
                Column { content() }
            }
        }
    }

    @Composable
    private fun Articles(ui: ArticleListUi, sources: List<SourceItem> = CHIP_SOURCES) {
        Column {
            if (ui.hasSources) {
                ArticlesHeader(
                    prefs = ui.prefs,
                    sources = sources,
                    counts = COUNTS,
                    hasTabs = true,
                    scroll = null,
                    actions = NO_FILTERS,
                )
            } else {
                ArticlesBareBar(hasTabs = true, actions = NO_FILTERS)
            }
            ArticleListPane(
                ui = ui,
                listState = LazyListState(),
                refreshing = false,
                onRefresh = {},
                actions = NO_ACTIONS,
                held = HeldCards(),
                onMarkAll = {},
                onMarkDay = {},
                empty = EmptyActions({}, {}),
            )
        }
    }

    private companion object {

        const val LIGHT_GROUND = 0.9

        const val DARK_GROUND = 0.05

        val NO_ACTIONS = object : ArticleActions {
            override fun open(card: ArticleCardUi) = Unit

            override fun toggleRead(card: ArticleCardUi) = Unit

            override fun share(card: ArticleCardUi) = Unit

            override fun copyLink(card: ArticleCardUi) = Unit

            override fun openInBrowser(card: ArticleCardUi) = Unit
        }

        val NO_FILTERS = FilterActions({}, {}, {}, {}, {}, {})

        // Made-up sources; layoutlib draws no icon, so each chip shows its monogram.
        val CHIP_SOURCES = listOf(
            "Example News" to "news.example",
            "Zprávy z regionu – přehled nejnovějších událostí" to "zpravy.example",
            "Forum" to "forum.example",
            "Weather" to "weather.example",
            "Radio" to "radio.example",
            "Library" to "library.example",
        ).mapIndexed { index, (name, host) -> SourceItem(index + 1L, SourceLabel(name, host)) }

        val MANY_SOURCES = CHIP_SOURCES +
            (7..16).map { SourceItem(it.toLong(), SourceLabel("Site $it", "site$it.example")) }

        val COUNTS = UnreadCounts(
            all = 1204,
            byFeed = mapOf(1L to 9, 2L to 1180, 3L to 21, 4L to 0, 5L to 18, 7L to 4, 15L to 2),
        )

        val NO_TABS = object : TabBarActions {
            override fun onArticles() = Unit

            override fun onTab(tab: WebTabUi) = Unit

            override fun onAdd() = Unit

            override fun onReload(tab: WebTabUi) = Unit

            override fun onOpenInBrowser(tab: WebTabUi) = Unit

            override fun onEdit(tab: WebTabUi) = Unit

            override fun onMove(tab: WebTabUi, move: TabMove) = Unit

            override fun onRemove(tab: WebTabUi) = Unit
        }

        // Made-up sites; layoutlib draws no icon, so each shows its monogram.
        val TABS = listOf(
            "https://www.scores.example/" to "Scores – live results",
            "https://forum.example/" to "Forum",
            "https://weather.example/" to null,
            "https://www.radio.example/" to "Radio",
            "https://maps.example/" to null,
        ).mapIndexed { index, (url, title) ->
            TabEntity(id = index + 1L, url = url, title = title, position = index)
        }

        val NAMED = TABS.mapIndexed { index, tab ->
            when (index) {
                0 -> tab.copy(name = "Scores")
                1 -> tab.copy(name = "A name long enough to be cut short at the label's widest")
                else -> tab
            }
        }

        val CROWDED = (1..12).map { TabEntity(id = it.toLong(), url = "https://site$it.example/", position = it) }

        val NO_SOURCE_ACTIONS = SourcesActions({}, {}, {}, {}, {}, {}, { _, _ -> true })

        val NO_ADD = object : AddSourceActions {
            override fun onInput(text: String) = Unit

            override fun onPaste() = Unit

            override fun onSubmit() = Unit

            override fun onChoose(link: FeedLink) = Unit

            override fun onConfirm() = Unit

            override fun onBack() = Unit

            override fun onClose() = Unit

            override fun onAddAsTab() = Unit
        }

        val CARDS = listOf(
            ArticleCardUi(
                id = 1, title = "A harbour town rebuilds its old lighthouse, stone by numbered stone",
                summary = "The council chose the slow way: every stone is lifted, numbered and set back " +
                    "where it was, and the work is open to visitors on Saturdays.",
                imageUrl = "https://img.example/1.jpg", link = "https://news.example/1", feedId = 1,
                source = "Example News", monogram = "E", time = LocalTime.of(18, 40), read = false,
                bigImageUrl = "https://img.example/1.jpg",
            ),
            ArticleCardUi(
                id = 2, title = "Nový jízdní řád přidá večerní spoje do Krkonoš",
                summary = "Od jara pojede poslední autobus o hodinu později a v sobotu přibude spoj " +
                    "s úschovnou kol.",
                imageUrl = null, link = "https://zpravy.example/2", feedId = 2,
                source = "Zprávy z regionu – přehled nejnovějších událostí z domova i ze světa",
                monogram = "Z", time = LocalTime.of(21, 15), read = true,
            ),
            ArticleCardUi(
                id = 3, title = "Show: a tiny text editor in one file", summary = null,
                imageUrl = null, link = "https://forum.example/3", feedId = 3,
                source = "Forum", monogram = "F", time = LocalTime.of(7, 5), read = false,
            ),
            ArticleCardUi(
                id = 4, title = "Night trains return to the northern line", summary = null,
                imageUrl = "https://img.example/4.jpg", link = "https://news.example/4", feedId = 1,
                source = "Example News", monogram = "E", time = LocalTime.of(8, 30), read = false,
            ),
        ).associateBy { it.id }

        // Yesterday 1, the big card, and 2, today 3, 4 and 5, the last out of the window.
        fun layoutOf(archive: Boolean, read: Set<Long> = setOf(2L)): ArticleLayout {
            val times = listOf(
                "2026-12-23T18:40", "2026-12-23T21:15", "2026-12-24T07:05", "2026-12-24T08:30", "2026-12-24T09:10",
            )
            val keys = times.mapIndexed { index, time ->
                val at = LocalDateTime.parse(time).toInstant(ZoneOffset.UTC).toEpochMilli()
                val id = index + 1L
                ArticleKey(
                    id = id,
                    time = at,
                    read = id in read,
                    hasImage = CARDS[id]?.imageUrl != null || id !in CARDS,
                    bigImage = CARDS[id]?.bigImageUrl != null,
                )
            }
            return ArticleLayout.of(keys, PREVIEW_NOW, ZoneOffset.UTC, archive)
        }

        val PREVIEW_NOW: Long = LocalDateTime.parse("2026-12-24T10:00").toInstant(ZoneOffset.UTC).toEpochMilli()

        val ARTICLES = ArticleListUi(
            prefs = PrefsEntity(),
            layout = layoutOf(archive = false),
            cards = CARDS,
            complete = true,
            loaded = true,
            hasSources = true,
            hasUnread = true,
        )

        // The big card and the rows read, as they stay in the list until the next sweep, against one unread.
        val ALL_READ_BUT_LAST = ARTICLES.copy(
            layout = layoutOf(archive = false, read = setOf(1L, 2L, 3L)),
            cards = CARDS.mapValues { (id, card) -> card.copy(read = id != 4L) },
        )

        val SOURCES = listOf(
            SourceRowUi(1, SourceLabel("Example News", "news.example"), "https://news.example/feed.xml",
                SourceStatus.Loaded(ArticleAge.Minutes(4))),
            SourceRowUi(2, SourceLabel("Zprávy z regionu", "zpravy.example"), "https://zpravy.example/rss",
                SourceStatus.Partial),
            SourceRowUi(3, SourceLabel("Forum", "forum.example"), "https://forum.example/rss",
                SourceStatus.Failed(FetchError.HTTP, 403)),
            SourceRowUi(4, SourceLabel("Storage", "s.example"), "https://s.example/rss",
                SourceStatus.Failed(FetchError.STORAGE, null)),
            SourceRowUi(6, SourceLabel("Radio", "radio.example"), "http://radio.example/",
                SourceStatus.Waiting(LocalTime.of(14, 5))),
            SourceRowUi(5, SourceLabel("new.example", "new.example"), "https://new.example/feed", SourceStatus.New),
        )

        val LONG_SOURCES = listOf(
            SourceRowUi(
                1,
                SourceLabel("Zprávy z regionu – přehled nejnovějších událostí z domova i ze světa", "zpravy.example"),
                "https://zpravy.example/rss/kategorie/domov-a-svet/nejnovejsi-udalosti.xml?format=rss2&limit=50",
                SourceStatus.Loaded(ArticleAge.Hours(2)),
            ),
            SourceRowUi(
                2,
                SourceLabel("Recent questions – a very long name of a questions and answers site", "qa.example"),
                "https://qa.example/feeds/questions/recent",
                SourceStatus.Failed(FetchError.HTTP, 429),
            ),
        ) + SOURCES.drop(2)

        val OPML_SUMMARY = OpmlSummary(
            toAdd = (1..12).map { OpmlSource("https://site$it.example/feed", null, null) },
            alreadyPresent = 3,
            unusable = 2,
            overCap = 1,
        )

        val FEED = SourceProbe.Feed(
            url = "https://example.org/feed.xml",
            title = "Example News",
            latestTitles = listOf(
                "A harbour town rebuilds its old lighthouse, stone by numbered stone",
                "Night trains return to the northern line",
                "The library opens on Sundays from January",
            ),
            siteUrl = "https://example.org/",
            fetched = FetchOutcome.Fresh(
                ParsedFeed(FeedFormat.RSS, "Example News", null, emptyList(), emptySet(), complete = true),
                null,
                null,
                null,
                null,
            ),
        )

        val PAGE = SourceProbe.Page(
            url = "https://example.org/",
            title = "Example",
            feeds = listOf(
                FeedLink("https://example.org/articles/feed", "Example – articles"),
                FeedLink("https://example.org/news/feed", "Example – news"),
                FeedLink("https://forum.example.org/index.php?action=xml;type=rss", "Example – forum"),
            ),
        )
    }
}
