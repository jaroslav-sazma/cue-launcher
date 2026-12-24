package app.cue.launcher.feature.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import app.cue.launcher.designsystem.Tokens
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withTimeoutOrNull

@Composable
internal fun ExpandingName(visible: Boolean, text: String, gap: Dp) {
    val motion = MaterialTheme.motionScheme
    AnimatedVisibility(
        visible = visible,
        enter = expandHorizontally(motion.defaultSpatialSpec(), Alignment.Start) + fadeIn(motion.defaultEffectsSpec()),
        exit = shrinkHorizontally(motion.defaultSpatialSpec(), Alignment.Start) + fadeOut(motion.fastEffectsSpec()),
    ) {
        Row {
            Spacer(Modifier.width(gap))
            Text(
                text = text,
                modifier = Modifier.widthIn(max = Tokens.Reader.nameMaxWidth),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// A selected item in a scrolling row is brought whole into view with the row's margin beside it, and
// kept there while its name grows. Only for that long: a count that changes later must not pull back
// a row the user scrolled away.
@Stable
internal class IntoView {

    val requester = BringIntoViewRequester()

    var size by mutableStateOf(IntSize.Zero)

    val modifier: Modifier = Modifier.bringIntoViewRequester(requester).onSizeChanged { size = it }
}

@Composable
internal fun rememberIntoView(selected: Boolean, margin: Dp? = null): IntoView {
    val view = remember { IntoView() }
    val px = with(LocalDensity.current) { margin?.toPx() ?: 0f }
    LaunchedEffect(view, selected, px) {
        if (!selected) return@LaunchedEffect
        withTimeoutOrNull(GROWTH_MILLIS) {
            snapshotFlow { view.size }.collectLatest { size ->
                view.requester.bringIntoView(Rect(-px, 0f, size.width + px, size.height.toFloat()))
            }
        }
    }
    return view
}

// Longer than the expressive scheme's default spatial spring takes to settle.
private const val GROWTH_MILLIS = 1_000L
