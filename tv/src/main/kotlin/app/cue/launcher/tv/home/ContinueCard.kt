package app.cue.launcher.tv.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.toTextStyle
import app.cue.launcher.tv.LocalAccentRoles
import app.cue.launcher.tv.R
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.currentReducedMotion
import app.cue.launcher.tv.continuewatching.ContinueItem
import app.cue.launcher.tv.spec
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade

internal val continueCardShape = RoundedCornerShape(TvTokens.Size.CardContinue.radius)

@Composable
internal fun RowCard(
    onClick: () -> Unit,
    onFocused: () -> Unit,
    fill: Color,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    edge: Color = TvTokens.ContinueCard.edge,
    description: String? = null,
    ghost: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    FocusTile(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = continueCardShape,
        ghost = ghost,
        fill = fill,
        edge = edge,
        edgeWidth = TvTokens.ContinueCard.edgeWidth,
        modifier = modifier
            .size(TvTokens.Size.CardContinue.w, TvTokens.Size.CardContinue.h)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier),
        content = content,
    )
}

// A card's focus look (02-DESIGN-TOKENY.md §7): scale, token shadow and ring. A key-up only clicks
// after this node saw the key go down, and a held OK fires onLongClick after the long-press timeout.
@Composable
internal fun FocusTile(
    onClick: () -> Unit,
    shape: Shape,
    fill: Color,
    edge: Color,
    edgeWidth: Dp,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    ring: Boolean = true,
    ghost: Boolean = false,
    focusable: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val ghostAlpha = rememberGhostAlpha(ghost)
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val reducedMotion = currentReducedMotion
    val spec = TvTokens.Motion.focusScale.spring.spec<Float>(reducedMotion)
    val focus by animateFloatAsState(if (focused) 1f else 0f, spec, label = "tileFocus")
    val shadow = rememberFocusShadow(shape)
    val pageActive = LocalPageActive.current
    Box(
        modifier = modifier
            .focusProperties { canFocus = focusable && pageActive() }
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            // Below the focus target on purpose, see PinnedLeftSpec.
            .graphicsLayer {
                // Reduced motion: the scale lands at once, only the ring and shadow fade.
                val grown = if (reducedMotion) (if (focused) 1f else 0f) else focus
                val scale = 1f + (TvTokens.Focus.Card.SCALE - 1f) * grown
                scaleX = scale
                scaleY = scale
            }
            .anchorGhost(ghostAlpha, shape)
            // Like the design's CSS box-shadow it is cut away under the tile, so a see-through tile
            // does not darken inside.
            .drawWithCache {
                val outline = shape.createOutline(size, layoutDirection, this)
                val cut = Path().apply { addOutline(outline) }
                onDrawBehind {
                    if (focus > 0f) {
                        clipPath(cut, ClipOp.Difference) { with(shadow) { draw(size, alpha = focus) } }
                    }
                }
            }
            .clip(shape)
            .background(fill)
            .border(edgeWidth, edge, shape),
    ) {
        content()
        // The ring fades in a layer of its own: its alpha read in composition would recompose the
        // tile on every frame of the focus animation.
        if (ring) {
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        alpha = focus
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    }
                    .border(TvTokens.Focus.Card.ring, TvTokens.Colors.focusRing, shape),
            )
        }
    }
}

@Composable
private fun rememberFocusShadow(shape: Shape): Painter {
    val graphics = LocalGraphicsContext.current
    return remember(graphics, shape) {
        val spec = TvTokens.Focus.Card.shadow
        graphics.shadowContext.createDropShadowPainter(
            shape,
            Shadow(radius = spec.blurRadius, offset = DpOffset(0.dp, spec.offsetY), alpha = spec.alpha),
        )
    }
}

@Composable
internal fun ContinueCard(
    item: ContinueItem,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
    ghost: Boolean = false,
) {
    var imageFailed by remember(item.imageUri) { mutableStateOf(item.imageUri == null) }
    RowCard(
        onClick = onClick,
        onLongClick = onLongClick,
        onFocused = onFocused,
        fill = TvTokens.ContinueCard.fallbackTone,
        modifier = modifier,
        description = item.title,
        ghost = ghost,
    ) {
        if (item.imageUri != null && !imageFailed) {
            CardImage(item.imageUri, onError = { imageFailed = true })
        }
        if (imageFailed) KeyArt(item.title)
        item.serviceLabel?.let { ServiceBadge(it) }
        item.progress?.let { ProgressBar(it) }
    }
}

@Composable
private fun CardImage(uri: String, onError: () -> Unit) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val request = remember(uri, density) {
        with(density) {
            ImageRequest.Builder(context)
                .data(uri)
                .size(TvTokens.Size.CardContinue.w.roundToPx(), TvTokens.Size.CardContinue.h.roundToPx())
                .crossfade(TvTokens.ContinueCard.IMAGE_FADE_MS)
                .build()
        }
    }
    AsyncImage(
        model = request,
        contentDescription = null,
        modifier = Modifier.fillMaxSize(),
        contentScale = ContentScale.Crop,
        onError = { onError() },
    )
}

@Composable
private fun BoxScope.KeyArt(title: String) {
    val role = TvTokens.ContinueCard.keyArt
    Text(
        text = title.uppercase(LocalConfiguration.current.locales[0]),
        modifier = Modifier
            .align(Alignment.BottomStart)
            .padding(
                start = TvTokens.ContinueCard.keyArtStart,
                end = TvTokens.ContinueCard.keyArtStart,
                bottom = TvTokens.ContinueCard.keyArtBottom,
            ),
        style = role.spec.toTextStyle(TvTokens.ContinueCard.keyArtInk),
        maxLines = role.maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun BoxScope.ServiceBadge(
    label: String,
    alignment: Alignment = Alignment.TopStart,
    ink: Color = TvTokens.Colors.textPrimary,
) {
    val shape = CircleShape
    Box(
        modifier = Modifier
            .align(alignment)
            .padding(TvTokens.Size.ServiceBadge.inset)
            .height(TvTokens.Size.ServiceBadge.h)
            .background(TvTokens.ContinueCard.badgeTone, shape)
            .border(TvTokens.Material.Thick.edgeWidth, TvTokens.Material.Thick.edge, shape)
            .padding(horizontal = TvTokens.Size.ServiceBadge.paddingH),
        contentAlignment = Alignment.Center,
    ) {
        PillText(
            text = label,
            style = TvTokens.ContinueCard.badge.spec.toTextStyle(ink),
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun BoxScope.ProgressBar(progress: Float) {
    val shape = RoundedCornerShape(TvTokens.Size.Progress.radius)
    val progressBar = TvTokens.Size.Progress
    Box(
        modifier = Modifier
            .align(Alignment.BottomStart)
            .padding(start = progressBar.inset, end = progressBar.inset, bottom = progressBar.bottom)
            .fillMaxWidth()
            .height(progressBar.h)
            .background(TvTokens.ContinueCard.progressTrack, shape),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(progress)
                .height(progressBar.h)
                .background(LocalAccentRoles.current.accent, shape),
        )
    }
}

@Composable
internal fun AccessCard(
    onClick: () -> Unit,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
    ghost: Boolean = false,
) {
    RowCard(
        onClick = onClick,
        onFocused = onFocused,
        fill = TvTokens.ContinueCard.noticeTone,
        modifier = modifier,
        edge = TvTokens.ContinueCard.noticeEdge,
        ghost = ghost,
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(TvTokens.ContinueCard.noticePadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(TvTokens.ContinueCard.noticeGap),
        ) {
            GlyphIcon(
                name = GLYPH_ACCESS,
                size = TvTokens.ContinueCard.noticeGlyph,
                tint = LocalAccentRoles.current.eyebrow,
            )
            Text(
                text = stringResource(R.string.tv_continue_access_card),
                style = TvTokens.Type.tab.spec.toTextStyle(TvTokens.Colors.textPrimary),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private const val GLYPH_ACCESS = "play-box-multiple-outline"
