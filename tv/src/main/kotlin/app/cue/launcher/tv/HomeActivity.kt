package app.cue.launcher.tv

import android.app.ActivityManager
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.luminance
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.cue.launcher.designsystem.CueTheme
import app.cue.launcher.designsystem.ThemeAccent
import app.cue.launcher.designsystem.glyph.loadMdiGlyphs
import app.cue.launcher.tv.home.HomeLook
import app.cue.launcher.tv.home.TvHome
import app.cue.launcher.tv.scenes.accentOf
import app.cue.launcher.tv.settings.Stored
import app.cue.launcher.tv.settings.stored
import app.cue.launcher.tv.system.minuteTicks
import coil3.SingletonImageLoader
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class HomeActivity : ComponentActivity() {

    private val graph by lazy { (application as TvApplication).graph }
    private val settings by lazy { graph.settings }
    private val services by lazy { graph.homeServices }
    private val scenes by lazy { graph.scenes }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        closeOtherTasks(intent)
        // The stored accent holds back the first frame (see below); its read starts here, beside
        // Compose's own start, instead of once the first composition asks for it. The store keeps
        // what it read for that collector. The glyph index is read alongside for the same reason,
        // so the header's icons can stand in the first frame; the process keeps it.
        lifecycleScope.launch { settings.accent.first() }
        lifecycleScope.launch { loadMdiGlyphs(assets) }
        SingletonImageLoader.setSafe { graph.imageLoader }
        setContent {
            // Nothing is drawn until the stored accent and the scene in force are known: the window's
            // flat ground for a frame, never a frame in a look that the right one then replaces. The
            // scenes follow the clock only while this collection runs, that is while the screen is
            // started.
            val stored by remember {
                combine(settings.accent, scenes.state(minuteTicks(this)), ::HomeLook).stored()
            }.collectAsStateWithLifecycle(Stored.Unread)
            (stored as? Stored.Read)?.let { Root(it.value) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        closeOtherTasks(intent)
    }

    // Trap: started as an app before the home task existed — from Google TV's apps row, then the home
    // switch's first Home — the launcher stays a task of its own beside the home one, holding a
    // second screen in a process the home service keeps alive, with its own launches for 2× Home;
    // launchMode and taskAffinity cannot fold them, as the system looks for a task only among those of
    // the same activity type. The HOME instance closes the others; without one — the home switch off,
    // the launcher started from the apps row — none is closed.
    private fun closeOtherTasks(intent: Intent) {
        if (!intent.hasCategory(Intent.CATEGORY_HOME)) return
        getSystemService(ActivityManager::class.java).appTasks.forEach { task ->
            try {
                val info = task.taskInfo ?: return@forEach
                if (info.taskId != taskId && !info.baseIntent.hasCategory(Intent.CATEGORY_HOME)) {
                    task.finishAndRemoveTask()
                }
            } catch (gone: IllegalArgumentException) {
                Log.w(TAG, "A task went away before it was closed (${gone.javaClass.simpleName})")
            }
        }
    }

    @Composable
    private fun Root(look: HomeLook) {
        val current = rememberUpdatedState(look)
        val accent = accentOf(look.accent, look.scenes.look)
        val roles = remember(accent) { AccentRoles.derive(accent) }
        val scheme = remember(roles) { roles.colorScheme() }
        // The TV has no wallpaper: the flat ground is what the contrast engine sees through glass.
        CueTheme(
            wallpaperLuminance = TvTokens.Colors.bg.luminance().toDouble(),
            isDark = true,
            accent = ThemeAccent.Custom(accent),
            seededScheme = scheme,
        ) {
            CompositionLocalProvider(
                LocalAccentRoles provides roles,
                LocalTvAppearance provides rememberTvAppearance(),
            ) {
                TvHome(services, current)
            }
        }
    }
}

private const val TAG = "HomeActivity"
