package app.cue.launcher.feature.reader

import android.content.res.Resources
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.zIndex
import app.cue.launcher.R
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.Tokens
import kotlinx.coroutines.launch

@Composable
internal fun ArticleItem(
    card: ArticleCardUi,
    greyed: Boolean,
    segment: Segment,
    big: Boolean,
    use24Hour: Boolean,
    actions: ArticleActions,
    segments: SegmentShapes,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    // Composed from the first open on, so its closing still animates; most cards never open one.
    var menuUsed by remember { mutableStateOf(false) }
    val state = rememberSwipeToDismissBoxState(positionalThreshold = { it * Tokens.Reader.SWIPE_THRESHOLD })
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    // Read in composition rather than followed by a coroutine per card: it changes only at the threshold.
    val armed = state.targetValue != SwipeToDismissBoxValue.Settled
    val threshold = remember { ThresholdCrossing() }
    SideEffect {
        if (armed && !threshold.armed) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
        threshold.armed = armed
    }
    val dragged by remember(state) { derivedStateOf { state.dismissDirection != SwipeToDismissBoxValue.Settled } }
    // Trap: the box runs onDismiss from an effect keyed by the callback itself, so a new lambda for the
    // card the toggle just changed would toggle it again. One callback for the item's life.
    val current by rememberUpdatedState(card)
    val onDismiss = remember(state, actions) {
        { _: SwipeToDismissBoxValue ->
            actions.toggleRead(current)
            scope.launch { state.reset() }
            Unit
        }
    }
    // The raised card draws over the rows and the header after it, which would cut off its shadow.
    Box(modifier = modifier.zIndex(if (menu) 1f else 0f)) {
        // A dragged card leaves its group, so all its corners are the outer ones.
        val shapes = if (dragged) segments.single else segments.of(segment)
        SwipeToDismissBox(
            state = state,
            backgroundContent = { SwipeBackground(state, card.read, armed, shapes.shape) },
            onDismiss = onDismiss,
        ) {
            ArticleCard(
                card = card,
                greyed = greyed,
                shapes = shapes,
                big = big,
                use24Hour = use24Hour,
                actions = actions,
                raised = menu,
                onMenu = {
                    menu = true
                    menuUsed = true
                },
            )
        }
        if (menuUsed) ArticleMenu(expanded = menu, card = card, actions = actions, onDismiss = { menu = false })
    }
}

@Composable
private fun SwipeBackground(state: SwipeToDismissBoxState, read: Boolean, armed: Boolean, shape: Shape) {
    val direction by remember(state) { derivedStateOf { state.dismissDirection } }
    if (direction == SwipeToDismissBoxValue.Settled) return
    val scheme = MaterialTheme.colorScheme
    val scale by animateFloatAsState(
        targetValue = if (armed) Tokens.Reader.SWIPE_ARMED_SCALE else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "swipe-glyph",
    )
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(shape)
            .background(scheme.primaryContainer)
            .padding(horizontal = Tokens.Reader.swipePadding),
        contentAlignment = if (direction == SwipeToDismissBoxValue.StartToEnd) {
            Alignment.CenterStart
        } else {
            Alignment.CenterEnd
        },
    ) {
        GlyphIcon(
            name = if (read) GLYPH_MARK_UNREAD else GLYPH_MARK_READ,
            modifier = Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
            size = Tokens.Reader.glyph,
            tint = scheme.onPrimaryContainer,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ArticleCard(
    card: ArticleCardUi,
    greyed: Boolean,
    shapes: ListItemShapes,
    big: Boolean,
    use24Hour: Boolean,
    actions: ArticleActions,
    raised: Boolean,
    onMenu: () -> Unit,
) {
    val bigImage = card.bigImageUrl?.takeIf { big }
    if (bigImage != null) {
        BigArticleCard(card, bigImage, greyed, shapes.shape, use24Hour, actions, raised, onMenu)
        return
    }
    val resources = LocalResources.current
    val menuLabel = stringResource(R.string.reader_card_menu)
    val haptics = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    val colors = ListItemDefaults.segmentedColors(
        containerColor = if (greyed) scheme.surfaceContainerLow else readerCard,
    )
    val resting = ListItemDefaults.elevation()
    val elevation = if (raised) ListItemDefaults.elevation(elevation = resting.draggedElevation) else resting
    // Read only when a screen reader asks, not with every card a scroll composes.
    val described = Modifier
        .fillMaxWidth()
        .semantics {
            customActions = articleActionsFor(card, actions, resources)
            if (card.read) stateDescription = resources.getString(R.string.reader_state_read)
        }
    val padding = PaddingValues(Tokens.Reader.cardPadding)
    val title: @Composable () -> Unit = { CardTitle(card, greyed) }
    val supporting: @Composable () -> Unit = { CardSupporting(card, greyed, use24Hour) }
    val trailing: (@Composable () -> Unit)? = card.imageUrl?.let { url -> { Thumbnail(card, url, greyed) } }
    if (card.link != null) {
        SegmentedListItem(
            onClick = { actions.open(card) },
            shapes = shapes,
            modifier = described,
            trailingContent = trailing,
            supportingContent = supporting,
            verticalAlignment = Alignment.Top,
            onLongClick = onMenu,
            onLongClickLabel = menuLabel,
            colors = colors,
            elevation = elevation,
            contentPadding = padding,
            content = title,
        )
    } else {
        SegmentedListItem(
            shapes = shapes,
            modifier = described.longPressOnly(menuLabel, haptics, onMenu),
            trailingContent = trailing,
            supportingContent = supporting,
            verticalAlignment = Alignment.Top,
            colors = colors,
            elevation = elevation,
            contentPadding = padding,
            content = title,
        )
    }
}

// Nothing to open, and a clickable would announce a tap all the same.
internal fun Modifier.longPressOnly(label: String, haptics: HapticFeedback, onLongPress: () -> Unit): Modifier =
    pointerInput(Unit) {
        detectTapGestures(
            onLongPress = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onLongPress()
            },
        )
    }.semantics {
        onLongClick(label) {
            onLongPress()
            true
        }
    }

internal fun articleActionsFor(
    card: ArticleCardUi,
    actions: ArticleActions,
    resources: Resources,
): List<CustomAccessibilityAction> = buildList {
    val toggle = if (card.read) R.string.reader_mark_unread else R.string.reader_mark_read
    add(accessibilityAction(resources.getString(toggle)) { actions.toggleRead(card) })
    if (card.link != null) {
        add(accessibilityAction(resources.getString(R.string.reader_share)) { actions.share(card) })
        add(accessibilityAction(resources.getString(R.string.reader_copy_link)) { actions.copyLink(card) })
        add(accessibilityAction(resources.getString(R.string.reader_open_in_browser)) { actions.openInBrowser(card) })
    }
}

private fun accessibilityAction(label: String, run: () -> Unit) = CustomAccessibilityAction(label) {
    run()
    true
}

@Composable
internal fun CardTitle(card: ArticleCardUi, greyed: Boolean, big: Boolean = false) {
    val typography = MaterialTheme.typography
    Text(
        text = card.title,
        style = when {
            // The theme's emphasis is one weight step, which leaves the larger title lighter than the
            // rows' under it; the big card leads, so it takes their weight, read or not.
            big && greyed -> typography.titleLarge.copy(fontWeight = typography.titleMedium.fontWeight)
            big -> typography.titleLargeEmphasized.copy(fontWeight = typography.titleMediumEmphasized.fontWeight)
            greyed -> typography.titleMedium
            else -> typography.titleMediumEmphasized
        },
        color = if (greyed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        maxLines = TITLE_LINES,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun CardSupporting(card: ArticleCardUi, greyed: Boolean, use24Hour: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val meta = MaterialTheme.typography.labelMedium
    val locale = LocalConfiguration.current.locales[0]
    Column(modifier = Modifier.padding(top = Tokens.Reader.cardTextGap)) {
        card.summary?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                maxLines = SUMMARY_LINES,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            modifier = Modifier.padding(top = Tokens.Reader.cardMetaTop),
            horizontalArrangement = Arrangement.spacedBy(Tokens.Reader.cardMetaGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SiteIcon(
                feedId = card.feedId,
                monogram = card.monogram,
                size = Tokens.Reader.cardSourceIcon,
                modifier = Modifier.alpha(if (greyed) Tokens.Reader.READ_ALPHA else 1f),
            )
            Text(
                text = card.source,
                modifier = Modifier.weight(1f, fill = false),
                style = meta,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = articleTimeText(card.time, use24Hour, locale),
                style = meta,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
            // The card's state description says it for a screen reader.
            if (card.read) {
                GlyphIcon(name = GLYPH_READ, size = Tokens.Reader.cardSourceIcon, tint = scheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun ArticlePlaceholder(
    segment: Segment,
    kind: CardKind,
    segments: SegmentShapes,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth().background(readerCard, segments.of(segment).shape)) {
        // The big card's picture grows with the card's width; its text does not.
        if (kind == CardKind.BIG) {
            Spacer(modifier = Modifier.fillMaxWidth().aspectRatio(Tokens.Reader.BIG_IMAGE_RATIO))
        }
        Spacer(
            modifier = Modifier.height(
                when (kind) {
                    CardKind.TEXT -> Tokens.Reader.placeholderTextHeight
                    CardKind.IMAGE -> Tokens.Reader.placeholderHeight
                    CardKind.BIG -> Tokens.Reader.placeholderBigTextHeight
                },
            ),
        )
    }
}

@Composable
private fun Thumbnail(card: ArticleCardUi, url: String, greyed: Boolean) {
    val modifier = Modifier
        .size(Tokens.Reader.cardImage)
        .alpha(if (greyed) Tokens.Reader.READ_ALPHA else 1f)
        .clip(RoundedCornerShape(Tokens.Reader.cardImageRadius))
        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
    val images = LocalArticleImages.current
    if (images == null) {
        Box(modifier)
    } else {
        val measure = if (card.measure) ({ images.sizes.shown(card.id, url) }) else null
        ArticleImage(url = url, images = images, modifier = modifier, onLoaded = measure)
    }
}

private class ThresholdCrossing {
    var armed = false
}

private const val TITLE_LINES = 3

private const val SUMMARY_LINES = 2

private const val GLYPH_READ = "check"

internal const val GLYPH_MARK_READ = "email-open-outline"

internal const val GLYPH_MARK_UNREAD = "email-mark-as-unread"
