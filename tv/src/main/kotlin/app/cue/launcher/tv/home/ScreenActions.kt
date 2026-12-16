package app.cue.launcher.tv.home

import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.database.SQLException
import android.util.Log
import app.cue.launcher.tv.apps.launchApp
import app.cue.launcher.tv.apps.openStoreSearch
import app.cue.launcher.tv.continuewatching.ContinueItem
import app.cue.launcher.tv.continuewatching.HiddenContinueEntity
import app.cue.launcher.tv.continuewatching.TextResources
import app.cue.launcher.tv.continuewatching.openContinueItem
import app.cue.launcher.tv.inputs.TvInput
import app.cue.launcher.tv.inputs.launchInput
import app.cue.launcher.tv.news.NewsHiddenEntity
import app.cue.launcher.tv.news.NewsItem
import app.cue.launcher.tv.news.openNewsItem
import androidx.compose.runtime.State
import app.cue.launcher.tv.notifications.AccessRoute
import app.cue.launcher.tv.notifications.NotificationShade
import app.cue.launcher.tv.notifications.OpenResult
import app.cue.launcher.tv.notifications.TvNotifications
import app.cue.launcher.tv.scenes.ManualChoice
import app.cue.launcher.tv.scenes.TvScenes
import app.cue.launcher.tv.settings.NewsKeySave
import app.cue.launcher.tv.system.ProfileInfo
import app.cue.launcher.tv.system.SystemRoute
import app.cue.launcher.tv.system.openFirst
import app.cue.launcher.tv.system.profileInfo
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal class ScreenActions(
    private val context: Context,
    text: TextResources,
    private val scope: CoroutineScope,
    services: TvHomeServices,
) : HomeActions,
    TextResources by text,
    TitleActions by ScreenTitleActions(context, scope, services),
    InputActions by ScreenInputActions(context, scope, services) {
    private val settings = services.settings
    private val scheduler = services.newsScheduler

    override fun launchApp(packageName: String): Relaunch? = context.launchApp(packageName)?.let(context::relaunchOf)

    override fun openStoreSearch(): Relaunch? = context.openStoreSearch()?.let(context::relaunchOf)

    override fun editDock(edit: (List<String>) -> List<String>) {
        scope.launch {
            try {
                settings.updateDock(edit)
            } catch (failure: IOException) {
                Log.w(TAG, "The dock could not be stored (${failure.javaClass.simpleName})")
            }
        }
    }

    override fun open(routes: List<SystemRoute>): SystemRoute? = context.openFirst(routes)

    override fun profile(): ProfileInfo = context.profileInfo()

    override fun setAccent(rgb: Int) {
        scope.launch {
            try {
                settings.setAccent(rgb)
            } catch (failure: IOException) {
                Log.w(TAG, "The accent could not be stored (${failure.javaClass.simpleName})")
            }
        }
    }

    // The key saved again leaves a refresh already under way alone rather than start it over.
    override fun setNewsKey(key: String, done: (Boolean) -> Unit) {
        scope.launch {
            scheduler.holdCatchUp()
            val saved = try {
                settings.setNewsKey(key)
            } catch (failure: IOException) {
                Log.w(TAG, "The API key could not be stored (${failure.javaClass.simpleName})")
                NewsKeySave.Failed
            }
            if (saved != NewsKeySave.Failed) {
                scheduler.ensureDaily()
                scheduler.refreshNow(restart = saved == NewsKeySave.Stored)
            }
            done(saved != NewsKeySave.Failed)
        }
    }

    override fun setNewsGenre(genre: String?) {
        scope.launch {
            try {
                settings.setNewsGenre(genre)
            } catch (failure: IOException) {
                Log.w(TAG, "The genre could not be stored (${failure.javaClass.simpleName})")
            }
        }
    }

    override fun setNewsCountry(country: String?, refresh: Boolean) {
        scope.launch {
            try {
                if (refresh) scheduler.holdCatchUp()
                settings.setNewsCountry(country)
                if (refresh) scheduler.refreshNow()
            } catch (failure: IOException) {
                Log.w(TAG, "The catalogue country could not be stored (${failure.javaClass.simpleName})")
            }
        }
    }

    override fun clearNewsKey(done: (Boolean) -> Unit) {
        scope.launch {
            val removed = try {
                settings.clearNewsKey()
                scheduler.cancel()
                true
            } catch (failure: IOException) {
                Log.w(TAG, "The API key could not be removed (${failure.javaClass.simpleName})")
                false
            }
            done(removed)
        }
    }
}

internal class ScreenScenes(
    private val scope: CoroutineScope,
    private val scenes: TvScenes,
    private val state: State<HomeLook>,
) : SceneSource {
    override val look: HomeLook get() = state.value

    override fun switchOn(sceneId: String, choice: ManualChoice) = store("switched on") {
        scenes.switchOn(sceneId, choice)
    }

    override fun switchOff(sceneId: String) = store("switched off") { scenes.switchOff(sceneId) }

    override fun delete(sceneId: String) = store("deleted") { scenes.delete(sceneId) }

    private fun store(what: String, change: suspend () -> Unit) {
        scope.launch {
            try {
                change()
            } catch (failure: IOException) {
                Log.w(TAG, "The scene could not be $what (${failure.javaClass.simpleName})")
            }
        }
    }
}

private class ScreenTitleActions(
    private val context: Context,
    private val scope: CoroutineScope,
    services: TvHomeServices,
) : TitleActions {
    private val settings = services.settings
    private val hiddenContinue = services.hiddenContinue
    private val newsDatabase = services.newsDatabase

    override fun openNews(item: NewsItem): Relaunch? = context.openNewsItem(item)?.let(context::relaunchOf)

    override fun openContinue(item: ContinueItem): Relaunch? = context.openContinueItem(item)?.let(context::relaunchOf)

    override fun hideContinue(item: ContinueItem) {
        scope.launch {
            try {
                hiddenContinue.hide(HiddenContinueEntity(item.key, item.lastEngagementMillis))
            } catch (failure: SQLException) {
                Log.w(TAG, "The hidden title could not be stored (${failure.javaClass.simpleName})")
            }
        }
    }

    override fun hideNews(showId: String) {
        scope.launch {
            try {
                newsDatabase.hidden().hide(NewsHiddenEntity(showId))
            } catch (failure: SQLException) {
                Log.w(TAG, "The hidden title could not be stored (${failure.javaClass.simpleName})")
            }
        }
    }

    override fun setNewsFilter(choice: String?) {
        scope.launch {
            try {
                settings.setNewsFilter(choice)
            } catch (failure: IOException) {
                Log.w(TAG, "The News filter could not be stored (${failure.javaClass.simpleName})")
            }
        }
    }
}

private class ScreenInputActions(
    private val context: Context,
    private val scope: CoroutineScope,
    services: TvHomeServices,
) : InputActions {
    private val settings = services.settings

    override fun setInputsRow(on: Boolean) {
        scope.launch {
            try {
                settings.setInputsRow(on)
            } catch (failure: IOException) {
                Log.w(TAG, "The Inputs row could not be switched (${failure.javaClass.simpleName})")
            }
        }
    }

    override fun launchInput(input: TvInput): Relaunch? = context.launchInput(input)?.let(context::relaunchOf)
}

// 2× Home starts the very intent that started (03-IMPLEMENTACE.md §6): a copy, already confined to
// what it may open, kept apart from the one the system holds. By then the app may be gone or refuse
// the link; nothing that throws may reach the home screen.
@Suppress("TooGenericExceptionCaught")
private fun Context.relaunchOf(started: Intent): Relaunch {
    val kept = Intent(started)
    return Relaunch {
        try {
            startActivity(Intent(kept))
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            false
        }
    }
}

internal class ResourceText(private val resources: Resources) : TextResources {
    override fun string(id: Int, vararg args: Any): String = resources.getString(id, *args)

    override fun plural(id: Int, quantity: Int, vararg args: Any): String =
        resources.getQuantityString(id, quantity, *args)
}

private const val TAG = "CueTvHome"

internal class ShadeActions(private val notifications: TvNotifications, private val state: State<NotificationShade>) :
    NotificationSource {
    override val shade: NotificationShade get() = state.value

    override fun refresh() = notifications.refresh()

    override fun accessRoute(): AccessRoute? = notifications.accessRoute()

    override fun openAccess(route: AccessRoute): Boolean = notifications.openAccess(route)

    override fun open(key: String): OpenResult = notifications.open(key)

    override fun dismiss(keys: List<String>) = notifications.dismiss(keys)
}
