package app.cue.launcher.feature.reader

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.room.withTransaction
import app.cue.launcher.data.reader.ReaderFiles
import app.cue.launcher.data.reader.ReaderLog
import app.cue.launcher.data.reader.ReaderRepository
import app.cue.launcher.data.reader.backup.ReaderBackup
import app.cue.launcher.data.reader.db.ReaderDao
import app.cue.launcher.data.reader.db.ReaderDatabase
import app.cue.launcher.data.reader.db.ReaderLoadDao
import app.cue.launcher.data.reader.feed.FeedParser
import app.cue.launcher.data.reader.feed.ImageSlots
import app.cue.launcher.data.reader.icons.IconFetcher
import app.cue.launcher.data.reader.icons.RoomIconStore
import app.cue.launcher.data.reader.load.ImageEviction
import app.cue.launcher.data.reader.load.LoadKind
import app.cue.launcher.data.reader.load.LoadState
import app.cue.launcher.data.reader.load.ReaderClock
import app.cue.launcher.data.reader.load.ReaderLoader
import app.cue.launcher.data.reader.load.ReaderStore
import app.cue.launcher.data.reader.load.ReaderTransactions
import app.cue.launcher.data.reader.net.FeedFetcher
import app.cue.launcher.data.reader.net.ReaderCalls
import app.cue.launcher.data.reader.opml.OpmlReader
import app.cue.launcher.data.reader.opml.OpmlTransfer
import app.cue.launcher.data.reader.opml.OpmlWriter
import app.cue.launcher.data.reader.sources.SourceFinder
import app.cue.launcher.data.reader.tabs.ReaderTabs
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.system.reader.PlatformIconDecoder
import app.cue.launcher.system.reader.PlatformNetwork
import app.cue.launcher.system.reader.PlatformReaderLog
import app.cue.launcher.system.reader.PlatformXml
import app.cue.launcher.system.reader.ReaderHttp
import app.cue.launcher.system.reader.ReaderImages
import dev.zacsweers.metro.DependencyGraph
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import dev.zacsweers.metro.createGraphFactory
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

abstract class ReaderScope private constructor()

class ReaderSizes(val imageSlots: ImageSlots, val iconPx: Int) {

    companion object {
        // A phone draws the big card only upright, so the card is never wider than the phone's upright
        // width; a tablet's is the content's.
        fun of(density: Float, smallestScreenWidth: Dp): ReaderSizes {
            val big = minOf(Tokens.Reader.contentMaxWidth, smallestScreenWidth - Tokens.Reader.listPadding * 2)
            return ReaderSizes(
                imageSlots = ImageSlots(
                    thumbnailPx = (Tokens.Reader.cardImage.value * density).roundToInt(),
                    bigPx = (big.value * density).roundToInt(),
                ),
                iconPx = (Tokens.Reader.siteIcon.value * density).roundToInt(),
            )
        }
    }
}

// Nothing of the launcher's graph, which this process never builds.
@DependencyGraph(ReaderScope::class)
interface ReaderGraph {

    val session: ReaderSession

    val http: ReaderHttp

    val loader: ReaderLoader

    val repository: ReaderRepository

    val store: ReaderStore

    val sources: SourceFinder

    val icons: IconFetcher

    val opml: OpmlTransfer

    val fetcher: FeedFetcher

    val database: ReaderDatabase

    val images: ReaderImages

    val imageSizes: ImageSizes

    val articles: ArticleListModel

    val unreadCounts: UnreadCountsModel

    val sourceItems: SourceItemsModel

    val siteIcons: SiteIcons

    val notices: ReaderNotices

    val clock: ReaderClock

    val tabs: ReaderTabs

    val backup: ReaderBackup

    val sizes: ReaderSizes

    val scope: CoroutineScope

    @Provides
    @SingleIn(ReaderScope::class)
    fun provideBackup(dao: ReaderDao, transactions: ReaderTransactions, clock: ReaderClock): ReaderBackup =
        ReaderBackup(dao, dao, transactions, clock)

    @Provides
    @SingleIn(ReaderScope::class)
    fun provideTabs(dao: ReaderDao, transactions: ReaderTransactions): ReaderTabs = ReaderTabs(dao, transactions)

    @Provides
    @SingleIn(ReaderScope::class)
    fun provideDatabase(application: Application): ReaderDatabase =
        Room.databaseBuilder(application, ReaderDatabase::class.java, ReaderFiles.DATABASE).build()

    @Provides
    fun provideDao(database: ReaderDatabase): ReaderDao = database.readerDao()

    @Provides
    fun provideLoadDao(dao: ReaderDao): ReaderLoadDao = dao

    @Provides
    fun provideTransactions(database: ReaderDatabase): ReaderTransactions = object : ReaderTransactions {
        override suspend fun <T> run(block: suspend () -> T): T = database.withTransaction { block() }
    }

    @Provides
    fun provideClock(): ReaderClock = ReaderClock.SYSTEM

    @Provides
    fun provideLog(): ReaderLog = PlatformReaderLog

    // The process's own: what runs in it is cancelled by the screen's stop, not by this scope. What
    // fails in it is logged; without the handler it would take the process down.
    @Provides
    @SingleIn(ReaderScope::class)
    fun provideScope(log: ReaderLog): CoroutineScope {
        val handler = CoroutineExceptionHandler { _, error -> log.warn("A reader task failed", error) }
        return CoroutineScope(SupervisorJob() + Dispatchers.IO + handler)
    }

    @Provides
    @SingleIn(ReaderScope::class)
    fun provideSession(
        http: ReaderHttp,
        loader: ReaderLoader,
        icons: IconFetcher,
        application: Application,
        scope: CoroutineScope,
    ): ReaderSession = ReaderSession(http.screen, loader, icons, PlatformNetwork(application), scope)

    @Provides
    @SingleIn(ReaderScope::class)
    fun provideImages(application: Application, http: ReaderHttp): ReaderImages = ReaderImages(application, http)

    @Provides
    @SingleIn(ReaderScope::class)
    fun provideImageSizes(images: ReaderImages, dao: ReaderDao, session: ReaderSession): ImageSizes =
        ImageSizes(images::sizeOf, dao::saveImageSize, session)

    @Provides
    @SingleIn(ReaderScope::class)
    fun provideArticles(
        repository: ReaderRepository,
        sourceItems: SourceItemsModel,
        clock: ReaderClock,
        scope: CoroutineScope,
    ): ArticleListModel = ArticleListModel(repository, sourceItems.items, clock, scope)

    @Provides
    @SingleIn(ReaderScope::class)
    fun provideUnreadCounts(repository: ReaderRepository, scope: CoroutineScope): UnreadCountsModel =
        UnreadCountsModel(repository.unreadCounts, scope)

    @Provides
    @SingleIn(ReaderScope::class)
    fun provideSourceItems(repository: ReaderRepository, scope: CoroutineScope): SourceItemsModel =
        SourceItemsModel(repository.feeds, scope)

    @Provides
    @SingleIn(ReaderScope::class)
    fun provideSiteIcons(dao: ReaderDao, session: ReaderSession): SiteIcons = SiteIcons(dao, session)

    @Provides
    @SingleIn(ReaderScope::class)
    fun provideNotices(): ReaderNotices = ReaderNotices()

    @Provides
    @SingleIn(ReaderScope::class)
    fun provideSizes(application: Application): ReaderSizes = with(application.resources) {
        ReaderSizes.of(displayMetrics.density, configuration.smallestScreenWidthDp.dp)
    }

    @Provides
    @SingleIn(ReaderScope::class)
    fun provideHttp(application: Application): ReaderHttp = ReaderHttp(application)

    @Provides
    @SingleIn(ReaderScope::class)
    fun provideCalls(http: ReaderHttp): ReaderCalls = ReaderCalls { http.client }

    @Provides
    @SingleIn(ReaderScope::class)
    fun provideFetcher(calls: ReaderCalls, sizes: ReaderSizes, log: ReaderLog): FeedFetcher =
        FeedFetcher(calls, FeedParser(PlatformXml.parsers, sizes.imageSlots), log)

    @Provides
    @SingleIn(ReaderScope::class)
    fun provideStore(dao: ReaderLoadDao, transactions: ReaderTransactions, log: ReaderLog): ReaderStore =
        ReaderStore(dao, transactions, log)

    @Provides
    fun provideImageEviction(images: ReaderImages): ImageEviction = images

    @Provides
    @SingleIn(ReaderScope::class)
    @Suppress("LongParameterList")
    fun provideLoader(
        dao: ReaderLoadDao,
        store: ReaderStore,
        fetcher: FeedFetcher,
        clock: ReaderClock,
        images: ImageEviction,
        scope: CoroutineScope,
    ): ReaderLoader = ReaderLoader(dao, store, { request, now -> fetcher.fetch(request, now) }, clock, images, scope)

    @Provides
    @SingleIn(ReaderScope::class)
    fun provideRepository(
        dao: ReaderDao,
        store: ReaderStore,
        clock: ReaderClock,
        images: ImageEviction,
        loader: ReaderLoader,
    ): ReaderRepository = ReaderRepository(dao, store, clock, images, loader.state)

    @Provides
    @SingleIn(ReaderScope::class)
    @Suppress("LongParameterList")
    fun provideSources(
        calls: ReaderCalls,
        fetcher: FeedFetcher,
        dao: ReaderLoadDao,
        store: ReaderStore,
        clock: ReaderClock,
        log: ReaderLog,
    ): SourceFinder = SourceFinder(calls, fetcher, dao, store, clock, log)

    @Provides
    @SingleIn(ReaderScope::class)
    @Suppress("LongParameterList")
    fun provideIcons(
        calls: ReaderCalls,
        dao: ReaderDao,
        sizes: ReaderSizes,
        clock: ReaderClock,
        scope: CoroutineScope,
        log: ReaderLog,
    ): IconFetcher = IconFetcher(calls, RoomIconStore(dao), PlatformIconDecoder(sizes.iconPx), clock, scope, log)

    @Provides
    @SingleIn(ReaderScope::class)
    fun provideOpml(dao: ReaderLoadDao, store: ReaderStore, loader: ReaderLoader, clock: ReaderClock): OpmlTransfer =
        OpmlTransfer(OpmlReader(PlatformXml.parsers), OpmlWriter(PlatformXml.serializers), dao, store, loader, clock)

    @DependencyGraph.Factory
    fun interface Factory {
        fun create(@Provides application: Application): ReaderGraph
    }
}

// What the user was told and has done since the process began, so a rebuilt activity does not tell it, or
// move the list, again.
class ReaderNotices {

    @Volatile
    var toldLoad = 0

    @Volatile
    var toldOffline = 0

    // The last load during or after which the list was scrolled or left, a card held or an article
    // opened or marked.
    @Volatile
    var touchedLoad = 0

    // The newest article not counted as new any more. It only rises.
    var seenUpTo by mutableStateOf<Long?>(null)
        private set

    fun seen(newest: Long?) {
        if (newest != null && newest > (seenUpTo ?: Long.MIN_VALUE)) seenUpTo = newest
    }

    fun opensWithNew(load: LoadState, list: ArticleLayout): Boolean =
        load.kind == LoadKind.OPEN && load.added > 0 && load.generation != touchedLoad &&
            NewArticles.any(list, seenUpTo)
}

// One graph per process, for every instance of the screen and the backup's bridge alike.
object ReaderGraphs {

    private val built = MutableStateFlow<ReaderGraph?>(null)

    val ready: StateFlow<ReaderGraph?> = built.asStateFlow()

    fun of(context: Context): ReaderGraph = built.value ?: synchronized(this) {
        built.value ?: createGraphFactory<ReaderGraph.Factory>().create(context.applicationContext as Application)
            .also { built.value = it }
    }

    // The graph if one was built, building none: a stop has nothing to stop before it.
    fun peek(): ReaderGraph? = built.value
}
