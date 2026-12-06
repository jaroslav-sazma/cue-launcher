package app.cue.launcher.tv.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.tv.material3.Text
import app.cue.launcher.designsystem.toTextStyle
import app.cue.launcher.tv.LocalTvAppearance
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.currentReducedMotion
import app.cue.launcher.tv.spec
import kotlin.math.abs

// Any side panel: the scrim, the slide, and the last content kept on screen while it leaves. body gets
// whether the panel is still the one open, not merely leaving. Without the scrim the screen dims what
// the panel does not concern itself, as the filter panel's design does.
@Composable
internal fun <T : Any> SidePanelLayer(
    content: T?,
    modifier: Modifier = Modifier,
    side: PanelSide = PanelSide.End,
    scrim: Boolean = true,
    body: @Composable (shown: T, active: Boolean) -> Unit,
) {
    var last by remember { mutableStateOf(content) }
    if (content != null) last = content
    val reducedMotion = currentReducedMotion
    val fade = TvTokens.Spring.EffectsDefault.spec<Float>(reducedMotion)
    val slide = TvTokens.Motion.panel.spring.spec<IntOffset>(reducedMotion)
    val slidePx = with(LocalDensity.current) { TvTokens.Panel.slide.roundToPx() } *
        if (side == PanelSide.End) 1 else -1
    val enter = if (reducedMotion) fadeIn(fade) else fadeIn(fade) + slideInHorizontally(slide) { slidePx }
    val exit = if (reducedMotion) fadeOut(fade) else fadeOut(fade) + slideOutHorizontally(slide) { slidePx }
    Box(modifier = modifier.fillMaxSize()) {
        if (scrim) {
            AnimatedVisibility(visible = content != null, enter = fadeIn(fade), exit = fadeOut(fade)) {
                Box(Modifier.fillMaxSize().background(TvTokens.Colors.scrimPanel))
            }
        }
        AnimatedVisibility(
            visible = content != null,
            modifier = Modifier.align(if (side == PanelSide.End) Alignment.TopEnd else Alignment.TopStart),
            enter = enter,
            exit = exit,
        ) {
            last?.let { shown -> body(shown, content != null) }
        }
    }
}

// Where a panel stands and what it is made of; the caller adds its focus handling in between.
internal fun Modifier.sidePanelBounds(
    side: PanelSide = PanelSide.End,
    width: Dp = TvTokens.Size.SidePanel.w,
): Modifier = padding(
    top = TvTokens.Panel.top,
    start = if (side == PanelSide.Start) TvTokens.Size.SidePanel.inset else 0.dp,
    end = if (side == PanelSide.End) TvTokens.Size.SidePanel.inset else 0.dp,
    bottom = TvTokens.Size.SidePanel.inset,
)
    .width(width)
    .fillMaxHeight()

@Composable
internal fun Modifier.sidePanelSurface(): Modifier = panelGlass()
    .semantics { isTraversalGroup = true }
    .padding(vertical = TvTokens.Panel.paddingV, horizontal = TvTokens.Panel.paddingH)

// Over a backdrop the panel is the regular glass; over the flat ground, where the blur has nothing to
// show, the denser tone (02-DESIGN-TOKENY.md §3). The tone eases between the two, the blur never does.
@Composable
private fun Modifier.panelGlass(): Modifier {
    val glass = LocalTvAppearance.current.glass
    val tone by animateColorAsState(
        targetValue = if (LocalOverBackdrop.current) glass.regular else glass.regularOnFlatBg,
        animationSpec = TvTokens.Spring.EffectsDefault.spec(currentReducedMotion),
        label = "panelTone",
    )
    val shadow = TvTokens.Material.Regular.shadow
    return dropShadow(panelShape) {
        radius = shadow.blurRadius.toPx()
        offset = Offset(0f, shadow.offsetY.toPx())
        alpha = shadow.alpha
    }
        .glassFill(
            state = LocalGlassState.current,
            look = glass.regularLook(panelShape, tone),
            reach = GlassReach.Everything,
        )
}

private val panelShape = RoundedCornerShape(TvTokens.Size.SidePanel.radius)

// Trap: a scrolling list clips at its bounds, which cut the selected row's scale, shadow and rounded
// corners where it meets them. Inside PanelList, focus keeps Panel.listRoom clear around the row it
// brings into view; the content is padded by as much at both ends (panelListPadding), and the list
// reaches that far up into the gap under the header (panelListRoom), so its first row does not move.
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PanelList(content: @Composable () -> Unit) {
    val room = with(LocalDensity.current) { TvTokens.Panel.listRoom.toPx() }
    val spec = remember(room) { RoomySpec(room) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

internal fun Modifier.panelListRoom(): Modifier = layout { measurable, constraints ->
    val room = TvTokens.Panel.listRoom.roundToPx()
    val placeable = measurable.measure(constraints.offset(vertical = room))
    layout(placeable.width, placeable.height - room) { placeable.place(0, -room) }
}

internal val panelListPadding = PaddingValues(vertical = TvTokens.Panel.listRoom)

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

// TalkBack announces the panel by its title as it opens, and the title is the panel's heading.
@Composable
internal fun PanelHeader(kicker: String, title: String) {
    Column(
        modifier = Modifier.semantics { paneTitle = title }.padding(
            start = TvTokens.Panel.itemPaddingH,
            end = TvTokens.Panel.itemPaddingH,
            top = TvTokens.Panel.headerPaddingTop,
            bottom = TvTokens.Panel.headerPaddingBottom,
        ),
        verticalArrangement = Arrangement.spacedBy(TvTokens.Panel.headerGap),
    ) {
        Text(
            text = kicker,
            style = TvTokens.Type.label.spec.toTextStyle(TvTokens.Colors.textTertiary),
            maxLines = 1,
        )
        Text(
            text = title,
            modifier = Modifier.semantics { heading() },
            style = TvTokens.Type.titlePanel.spec.toTextStyle(TvTokens.Colors.textPrimary),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun PanelDivider(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .padding(horizontal = TvTokens.Panel.itemPaddingH, vertical = TvTokens.Panel.dividerGap)
            .fillMaxWidth()
            .height(TvTokens.Panel.divider)
            .background(LocalTvAppearance.current.glass.regularEdge),
    )
}

@Composable
internal fun PanelItemLabel(label: String, selected: Boolean, modifier: Modifier = Modifier) {
    val role = if (selected) TvTokens.Panel.itemSelected else TvTokens.Panel.item
    Text(
        text = label,
        modifier = modifier,
        style = role.spec.toTextStyle(if (selected) TvTokens.Focus.Control.content else TvTokens.Colors.textOnBackdrop),
        maxLines = role.maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

// A row of a panel as the options panel draws it: lifted onto the focus fill when selected. A row
// with a second line grows past the token height by its padding.
@Composable
internal fun PanelItemFrame(
    selected: Boolean,
    modifier: Modifier = Modifier,
    tall: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(TvTokens.Size.SidePanel.itemRadius)
    val shadow = TvTokens.Panel.itemShadow
    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (tall) {
                    Modifier.heightIn(min = TvTokens.Size.SidePanel.itemH)
                } else {
                    Modifier.height(TvTokens.Size.SidePanel.itemH)
                },
            )
            .scale(if (selected) TvTokens.Panel.ITEM_SELECTED_SCALE else 1f)
            .then(
                if (selected) {
                    Modifier
                        .dropShadow(shape) {
                            radius = shadow.blurRadius.toPx()
                            offset = Offset(0f, shadow.offsetY.toPx())
                            alpha = shadow.alpha
                        }
                        .background(TvTokens.Focus.Control.fill, shape)
                        .semantics { liveRegion = LiveRegionMode.Polite }
                } else {
                    Modifier
                },
            )
            .padding(
                horizontal = TvTokens.Panel.itemPaddingH,
                vertical = if (tall) TvTokens.Settings.rowPaddingV else 0.dp,
            ),
        contentAlignment = Alignment.CenterStart,
        content = content,
    )
}
