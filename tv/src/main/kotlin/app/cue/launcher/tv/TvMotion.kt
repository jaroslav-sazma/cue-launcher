package app.cue.launcher.tv

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import app.cue.launcher.designsystem.spatialDefaultSpec
import app.cue.launcher.designsystem.spatialFastSpec

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun <T> TvTokens.Spring.spec(reducedMotion: Boolean): FiniteAnimationSpec<T> = when (this) {
    TvTokens.Spring.EffectsFast -> MaterialTheme.motionScheme.fastEffectsSpec()
    TvTokens.Spring.EffectsDefault -> MaterialTheme.motionScheme.defaultEffectsSpec()
    TvTokens.Spring.SpatialDefault -> spatialDefaultSpec(reducedMotion)
    TvTokens.Spring.SpatialFast -> spatialFastSpec(reducedMotion)
}

// A move or a resize under reduced motion lands at once (02-DESIGN-TOKENY.md §8). At the animator
// scale of zero Compose already ends every animation at once, fades included; the snap says so in the
// spec rather than leaning on the scale.
@Composable
fun <T> TvTokens.Transition.moveSpec(reducedMotion: Boolean): FiniteAnimationSpec<T> =
    if (reducedMotion) snap() else spring.spec(reducedMotion = false)

val currentReducedMotion: Boolean
    @Composable @ReadOnlyComposable get() = LocalTvAppearance.current.reducedMotion
