package app.cue.launcher.tv.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.offset
import app.cue.launcher.tv.TvTokens
import kotlin.math.abs

// Trap: a scrolling list clips at its bounds, which cut the selected row's scale, shadow and rounded
// corners where it meets them. The content is padded by Panel.listRoom at both ends
// (panelListPadding), and the list reaches that far up into the gap under the header
// (panelListRoom), so its first row does not move. An end the list can scroll past fades out over
// Panel.listFade instead of cutting a row mid-line, and inside PanelList focus keeps that much clear
// around the row it brings into view, so the selected row never fades.
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PanelList(content: @Composable () -> Unit) {
    val room = with(LocalDensity.current) { TvTokens.Panel.listFade.toPx() }
    val spec = remember(room) { RoomySpec(room) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

internal fun Modifier.panelListRoom(list: ScrollableState): Modifier = layout { measurable, constraints ->
    val room = TvTokens.Panel.listRoom.roundToPx()
    val placeable = measurable.measure(constraints.offset(vertical = room))
    layout(placeable.width, placeable.height - room) { placeable.place(0, -room) }
}.fadingEnds(list)

internal val panelListPadding = PaddingValues(vertical = TvTokens.Panel.listRoom)

// The mask's layer reaches over the panel's padding, where the selected row's scale spills, so the
// sides are cut no closer than the panel's own edge. Scrolled to neither end, there is no layer.
internal fun Modifier.fadingEnds(list: ScrollableState): Modifier = drawWithCache {
    val fade = TvTokens.Panel.listFade.toPx().coerceAtMost(size.height / 2)
    val spill = TvTokens.Panel.paddingH.toPx()
    val band = Size(size.width + spill * 2, fade)
    val bounds = Rect(-spill, 0f, size.width + spill, size.height)
    val layer = Paint()
    val mask = TvTokens.Panel.listFadeMask
    val topFade = Brush.verticalGradient(mask, endY = fade)
    val bottomStart = size.height - fade
    val bottomFade = Brush.verticalGradient(mask.asReversed(), startY = bottomStart, endY = size.height)
    onDrawWithContent {
        val top = list.canScrollBackward
        val bottom = list.canScrollForward
        if (!top && !bottom) {
            drawContent()
            return@onDrawWithContent
        }
        drawContext.canvas.saveLayer(bounds, layer)
        drawContent()
        if (top) drawRect(topFade, Offset(-spill, 0f), band, blendMode = BlendMode.DstIn)
        if (bottom) drawRect(bottomFade, Offset(-spill, bottomStart), band, blendMode = BlendMode.DstIn)
        drawContext.canvas.restore()
    }
}

// The default spec's least scroll, for the row grown by room on either side; like any spec it is
// asked on every frame and returns the distance still to go.
@OptIn(ExperimentalFoundationApi::class)
private class RoomySpec(private val room: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val leading = offset - room
        val trailing = offset + size + room - containerSize
        return when {
            leading >= 0f && trailing <= 0f -> 0f
            leading < 0f && trailing > 0f -> 0f
            abs(leading) < abs(trailing) -> leading
            else -> trailing
        }
    }
}
