package app.cue.launcher.tv

import android.os.Bundle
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
        // The stored accent holds back the first frame (see below); its read starts here, beside
        // Compose's own start, instead of once the first composition asks for it. The store keeps
        // what it read for that collector.
        lifecycleScope.launch { settings.accent.first() }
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
