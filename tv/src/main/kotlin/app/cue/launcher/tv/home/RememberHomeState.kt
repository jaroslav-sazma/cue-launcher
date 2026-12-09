package app.cue.launcher.tv.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cue.launcher.tv.apps.TvApp
import app.cue.launcher.tv.settings.StoredDock
import kotlinx.coroutines.CoroutineScope

// The screen's state over the services, with what it asks of the system behind its interfaces.
@Composable
internal fun rememberHomeState(
    services: TvHomeServices,
    look: State<HomeLook>,
    apps: State<List<TvApp>?>,
    storedDock: State<StoredDock?>,
    scope: CoroutineScope,
    features: FeatureActions,
): TvHomeState {
    val context = LocalContext.current
    val resources = LocalResources.current
    val newsKey = services.settings.newsKeyStatus.collectAsStateWithLifecycle(null)
    val page = rememberSaveable { mutableStateOf(TvPage.Home) }
    val shade = services.notifications.shade.collectAsStateWithLifecycle()
    return remember(context, services) {
        TvHomeState(
            apps,
            storedDock,
            ScreenActions(context, ResourceText(resources), scope, services),
            page,
            newsKey,
            ShadeActions(services.notifications, shade),
            ScreenScenes(scope, services.scenes, look),
            features,
        )
    }
}
