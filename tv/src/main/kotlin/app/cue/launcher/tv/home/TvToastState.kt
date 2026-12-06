package app.cue.launcher.tv.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import app.cue.launcher.designsystem.toTextStyle
import app.cue.launcher.tv.LocalTvAppearance
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.currentReducedMotion
import app.cue.launcher.tv.spec
import kotlinx.coroutines.delay

@Stable
class TvToastState {
    var message: Message? by mutableStateOf(null)
        private set

    private var shown = 0L

    fun show(text: String) {
        message = Message(text, ++shown)
    }

    fun dismiss(message: Message) {
        if (this.message == message) this.message = null
    }

    data class Message(val text: String, val id: Long)
}

@Composable
internal fun TvToast(state: TvToastState, modifier: Modifier = Modifier) {
    val message = state.message
    var last by remember { mutableStateOf(message) }
    if (message != null) last = message
    LaunchedEffect(message) {
        if (message != null) {
            delay(TvTokens.Behavior.TOAST_MS)
            state.dismiss(message)
        }
    }
    val slide = with(LocalDensity.current) { TvTokens.Toast.slide.roundToPx() }
    val reducedMotion = currentReducedMotion
    val fade = TvTokens.Motion.toast.spring.spec<Float>(reducedMotion)
    val move = TvTokens.Motion.toast.spring.spec<IntOffset>(reducedMotion)
    val enter = if (reducedMotion) fadeIn(fade) else fadeIn(fade) + slideInVertically(move) { slide }
    val exit = if (reducedMotion) fadeOut(fade) else fadeOut(fade) + slideOutVertically(move) { slide }
    val glass = LocalTvAppearance.current.glass
    val shape = CircleShape
    Box(modifier = modifier, contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            visible = message != null,
            modifier = Modifier.padding(bottom = TvTokens.Toast.bottom),
            enter = enter,
            exit = exit,
        ) {
            Box(
                modifier = Modifier
                    .height(TvTokens.Toast.height)
                    .background(glass.regularOnFlatBg, shape)
                    .border(TvTokens.Material.Regular.edgeWidth, glass.regularEdge, shape)
                    .padding(horizontal = TvTokens.Toast.paddingH)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                contentAlignment = Alignment.Center,
            ) {
                PillText(
                    text = last?.text.orEmpty(),
                    style = TvTokens.Type.tab.spec.toTextStyle(TvTokens.Colors.textPrimary),
                )
            }
        }
    }
}
