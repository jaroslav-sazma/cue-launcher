package app.cue.launcher.tv

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import app.cue.launcher.designsystem.reducedMotionAt

// Android TV 14 has no reduce-transparency switch, so the opaque glass follows what it does have: the
// animator duration scale at zero ("Remove animations"), read again whenever the screen starts, since
// changing it does not restart the activity. Opaque glass for a TV too slow to blur waits on profiling.
@Immutable
data class TvAppearance(val reducedMotion: Boolean, val reducedTransparency: Boolean) {

    val glass: GlassTones get() = if (reducedTransparency) GlassTones.Opaque else GlassTones.Live

    companion object {
        fun of(animatorDurationScale: Float): TvAppearance {
            val reducedMotion = reducedMotionAt(animatorDurationScale)
            return TvAppearance(reducedMotion = reducedMotion, reducedTransparency = reducedMotion)
        }
    }
}

// The glass tones of 02-DESIGN-TOKENY.md §3: see-through over a live blur, or the reduced-transparency
// tones where there is none. The thin glass has no opaque tone of its own in tokens.json; the regular
// one keeps the dock's tray apart from the flat ground.
@Immutable
data class GlassTones(
    val thin: Color,
    val thinEdge: Color,
    val regular: Color,
    val regularOnFlatBg: Color,
    val regularEdge: Color,
    val thick: Color,
    val thickEdge: Color,
    val blurs: Boolean,
) {
    companion object {
        val Live = GlassTones(
            thin = TvTokens.Material.Thin.tone,
            thinEdge = TvTokens.Material.Thin.edge,
            regular = TvTokens.Material.Regular.tone,
            regularOnFlatBg = TvTokens.Material.Regular.toneOnFlatBg,
            regularEdge = TvTokens.Material.Regular.edge,
            thick = TvTokens.Material.Thick.tone,
            thickEdge = TvTokens.Material.Thick.edge,
            blurs = true,
        )

        val Opaque = with(TvTokens.Material.ReducedTransparency) {
            GlassTones(
                thin = regular,
                thinEdge = edge,
                regular = regular,
                regularOnFlatBg = regular,
                regularEdge = edge,
                thick = thick,
                thickEdge = edge,
                blurs = false,
            )
        }
    }
}

val LocalTvAppearance = staticCompositionLocalOf { TvAppearance(reducedMotion = false, reducedTransparency = false) }

@Composable
fun rememberTvAppearance(): TvAppearance {
    val resolver = LocalContext.current.contentResolver
    val read = remember(resolver) {
        {
            TvAppearance.of(Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f))
        }
    }
    var appearance by remember(read) { mutableStateOf(read()) }
    LifecycleStartEffect(read) {
        appearance = read()
        onStopOrDispose { }
    }
    return appearance
}
