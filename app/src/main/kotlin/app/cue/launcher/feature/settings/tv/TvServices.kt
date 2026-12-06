package app.cue.launcher.feature.settings.tv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.compose.LifecycleStartEffect
import app.cue.launcher.system.tvmanage.TvManagement
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.job

// A provider, not the service: the graph builds it the first time the TV screen opens.
val LocalTvManagement = staticCompositionLocalOf<() -> TvManagement> { error("No TV management provided") }

@Composable
internal fun rememberTvManagement(): TvManagement {
    val provide = LocalTvManagement.current
    return remember(provide) { provide() }
}

// Where the TV screens run their contacts: a tap's as much as an opening's ends with onStop, so no
// connection to a TV outlives the screen being shown.
@Composable
internal fun rememberStartedScope(): CoroutineScope {
    val composition = rememberCoroutineScope()
    val scope = remember(composition) {
        CoroutineScope(composition.coroutineContext + SupervisorJob(composition.coroutineContext.job))
    }
    LifecycleStartEffect(scope) {
        onStopOrDispose { scope.coroutineContext.cancelChildren() }
    }
    return scope
}
