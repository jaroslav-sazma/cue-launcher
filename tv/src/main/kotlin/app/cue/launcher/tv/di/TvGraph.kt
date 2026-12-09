package app.cue.launcher.tv.di

import android.app.Application
import android.os.Build
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStoreFile
import androidx.room.Room
import app.cue.launcher.engine.WallClock
import app.cue.launcher.tv.adb.AdbLink
import app.cue.launcher.tv.adb.KeystoreAdbKeys
import app.cue.launcher.tv.adb.LoopbackAdbDialer
import app.cue.launcher.tv.adb.adbKeyName
import app.cue.launcher.tv.adb.usbDebuggingOn
import app.cue.launcher.tv.continuewatching.CONTINUE_MIGRATION_1_2
import app.cue.launcher.tv.continuewatching.ContinueDatabase
import app.cue.launcher.tv.continuewatching.HiddenContinueDao
import app.cue.launcher.tv.continuewatching.YoutubeHistory
import app.cue.launcher.tv.helper.HelperBuild
import app.cue.launcher.tv.helper.HelperLink
import app.cue.launcher.tv.home.TvHomeServices
import app.cue.launcher.tv.manage.ManageState
import app.cue.launcher.tv.manage.ManageStateSerializer
import app.cue.launcher.tv.manage.SchedulerFollowUp
import app.cue.launcher.tv.manage.TvConfig
import app.cue.launcher.tv.news.NewsScheduler
import app.cue.launcher.tv.scenes.SceneStore
import app.cue.launcher.tv.settings.NewsKeyCipher
import app.cue.launcher.tv.news.NewsDao
import app.cue.launcher.tv.news.NewsDatabase
import app.cue.launcher.tv.news.TvWorkerFactory
import app.cue.launcher.tv.notifications.TvNotifications
import app.cue.launcher.tv.scenes.SCENES_DIR
import app.cue.launcher.tv.scenes.SCENES_LOG_TAG
import app.cue.launcher.tv.scenes.SceneFiles
import app.cue.launcher.tv.scenes.TvScenes
import app.cue.launcher.tv.settings.TvSettings
import app.cue.launcher.tv.settings.TvSettingsRepository
import app.cue.launcher.tv.settings.TvSettingsSerializer
import app.cue.launcher.tv.tvImageLoader
import coil3.ImageLoader
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.DependencyGraph
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

@DependencyGraph(AppScope::class)
interface TvGraph {

    val settings: TvSettingsRepository

    val notifications: TvNotifications

    val scenes: TvScenes

    // Resolved by the home screen's first composition, never by the process start.
    val homeServices: TvHomeServices

    val workerFactory: TvWorkerFactory

    val imageLoader: ImageLoader

    // The helper's provider reaches these; it runs before any screen has resolved them.
    val helperLink: HelperLink

    val helperBuild: HelperBuild

    val youtubeHistory: YoutubeHistory

    // Google TV has no system accent to follow, so the user's lives here. Like every app file it is
    // kept per Android user, which gives each TV profile its own.
    @Provides
    @SingleIn(AppScope::class)
    fun provideSettingsStore(application: Application): DataStore<TvSettings> = DataStoreFactory.create(
        serializer = TvSettingsSerializer,
        // Without it an unreadable file fails every read, and the home screen with it, for good.
        corruptionHandler = ReplaceFileCorruptionHandler { TvSettingsSerializer.defaultValue },
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
        produceFile = { application.dataStoreFile(SETTINGS_FILE) },
    )

    // The phones paired with this profile, apart from the settings a phone edits.
    @Provides
    @SingleIn(AppScope::class)
    fun provideManageStore(application: Application): DataStore<ManageState> = DataStoreFactory.create(
        serializer = ManageStateSerializer,
        corruptionHandler = ReplaceFileCorruptionHandler { ManageStateSerializer.defaultValue },
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
        produceFile = { application.dataStoreFile(MANAGE_FILE) },
    )

    @Provides
    @SingleIn(AppScope::class)
    fun provideNewsDatabase(application: Application): NewsDatabase =
        Room.databaseBuilder(application, NewsDatabase::class.java, NewsDatabase.NAME)
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()

    @Provides
    fun provideNewsDao(database: NewsDatabase): NewsDao = database.news()

    @Provides
    @SingleIn(AppScope::class)
    fun provideContinueDatabase(application: Application): ContinueDatabase =
        Room.databaseBuilder(application, ContinueDatabase::class.java, ContinueDatabase.NAME)
            .addMigrations(CONTINUE_MIGRATION_1_2)
            .build()

    @Provides
    fun provideHiddenContinueDao(database: ContinueDatabase): HiddenContinueDao = database.hidden()

    @Provides
    fun provideWallClock(): WallClock = WallClock.SYSTEM

    @Provides
    @SingleIn(AppScope::class)
    fun provideTvConfig(
        settings: TvSettingsRepository,
        scenes: SceneStore,
        clock: WallClock,
        scheduler: NewsScheduler,
    ): TvConfig =
        TvConfig(settings, scenes, clock, SchedulerFollowUp(scheduler), NewsKeyCipher::seal, NewsKeyCipher::open)

    @Provides
    fun provideSceneFiles(application: Application): SceneFiles =
        SceneFiles(File(application.filesDir, SCENES_DIR)) { Log.w(SCENES_LOG_TAG, it) }

    // One per process, so one connection at a time whichever screen asks; the key is made only by a
    // confirmation page's fingerprint or approve().
    @Provides
    @SingleIn(AppScope::class)
    fun provideAdbLink(application: Application, settings: TvSettingsRepository): AdbLink = AdbLink(
        LoopbackAdbDialer(),
        { usbDebuggingOn(application.contentResolver) },
        KeystoreAdbKeys(),
        { adbKeyName(Build.MODEL) },
        settings,
    )

    // Built for the first image a row fetches, not with the graph.
    @Provides
    @SingleIn(AppScope::class)
    fun provideImageLoader(application: Application): ImageLoader = tvImageLoader(application)

    @DependencyGraph.Factory
    fun interface Factory {
        fun create(@Provides application: Application): TvGraph
    }
}

private const val SETTINGS_FILE = "tv_settings.json"
private const val MANAGE_FILE = "tv_manage.json"
