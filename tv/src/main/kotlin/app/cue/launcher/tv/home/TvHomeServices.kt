package app.cue.launcher.tv.home

import androidx.compose.runtime.Stable
import app.cue.launcher.tv.adb.AdbLink
import app.cue.launcher.tv.apps.TvAppsSource
import app.cue.launcher.tv.continuewatching.CombinedContinueSource
import app.cue.launcher.tv.continuewatching.HiddenContinueDao
import app.cue.launcher.tv.continuewatching.YoutubeHistory
import app.cue.launcher.tv.helper.BootReceiverSwitch
import app.cue.launcher.tv.helper.HelperBuild
import app.cue.launcher.tv.helper.HelperLink
import app.cue.launcher.tv.inputs.TvInputsSource
import app.cue.launcher.tv.manage.TvManage
import app.cue.launcher.tv.news.NewsDatabase
import app.cue.launcher.tv.news.NewsScheduler
import app.cue.launcher.tv.notifications.TvNotifications
import app.cue.launcher.tv.scenes.TvScenes
import app.cue.launcher.tv.settings.TvSettingsRepository
import dev.zacsweers.metro.Inject

// Unscoped: each home screen gets its own sources, whose caches go with it, over the process's
// singletons.
@Suppress("LongParameterList") // what the home screen reaches, resolved in one go when it first composes
@Stable
@Inject
class TvHomeServices(
    val continueWatching: CombinedContinueSource,
    val apps: TvAppsSource,
    val settings: TvSettingsRepository,
    val notifications: TvNotifications,
    val newsDatabase: NewsDatabase,
    val hiddenContinue: HiddenContinueDao,
    val newsScheduler: NewsScheduler,
    val scenes: TvScenes,
    val inputs: TvInputsSource,
    val manage: TvManage,
    val adb: AdbLink,
    val helper: HelperLink,
    val helperBuild: HelperBuild,
    val bootSwitch: BootReceiverSwitch,
    val youtubeHistory: YoutubeHistory,
)
