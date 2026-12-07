package app.cue.launcher.tv.home

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Surface
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.toTextStyle
import app.cue.launcher.tv.LocalAccentRoles
import app.cue.launcher.tv.LocalTvAppearance
import app.cue.launcher.tv.R
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.currentReducedMotion
import app.cue.launcher.tv.moveSpec
import app.cue.launcher.tv.notifications.NotificationBadge

// ↓ is taken here rather than left to the geometric search, which would pick whatever lies below
// the item instead of the anchor.
@Composable
internal fun HeaderBar(
    page: TvPage,
    profileLabel: String,
    focus: HeaderFocus,
    onItem: (HeaderItem) -> Unit,
    onDown: () -> Unit,
    modifier: Modifier = Modifier,
    pages: List<TvPage> = TvPage.entries,
    badge: NotificationBadge? = null,
    enabled: () -> Boolean = { true },
) {
    var focusInside by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .onFocusChanged { focusInside = it.hasFocus }
            .onPreviewKeyEvent { event ->
                if (event.key != Key.DirectionDown) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyDown) onDown()
                true
            }
            .fillMaxWidth()
            .padding(horizontal = TvTokens.Layout.Safe.horizontal)
            .padding(top = TvTokens.Layout.Header.top)
            .height(TvTokens.Layout.Header.height),
        horizontalArrangement = Arrangement.spacedBy(TvTokens.Header.itemGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HeaderGroup {
            ExpandingHeaderButton(
                label = profileLabel,
                onClick = { onItem(HeaderItem.Profile) },
                modifier = Modifier.headerItem(focus, HeaderItem.Profile, enabled),
            ) { HeaderGlyph(GLYPH_PROFILE) }
        }
        HeaderGroup {
            ExpandingHeaderButton(
                label = stringResource(R.string.tv_header_search),
                onClick = { onItem(HeaderItem.Search) },
                modifier = Modifier.headerItem(focus, HeaderItem.Search, enabled),
            ) { HeaderGlyph(GLYPH_SEARCH) }
            pages.forEach { tab ->
                val item = HeaderItem.Tab(tab)
                HeaderTab(
                    label = stringResource(tab.label),
                    active = tab == page,
                    focusInHeader = focusInside,
                    onClick = { onItem(item) },
                    modifier = Modifier.headerItem(focus, item, enabled),
                )
            }
        }
        SystemGroup(focus, onItem, badge, enabled)
        Spacer(Modifier.weight(1f))
        HeaderClock()
    }
}

@Composable
private fun SystemGroup(
    focus: HeaderFocus,
    onItem: (HeaderItem) -> Unit,
    badge: NotificationBadge?,
    enabled: () -> Boolean,
) {
    HeaderGroup {
        // Returns with the Home Assistant integration, with UnavailableHeaderGlyph below.
        // UnavailableHeaderGlyph(
        //     glyph = GLYPH_HOME_ASSISTANT,
        //     description = stringResource(R.string.tv_header_home_assistant),
        // )
        ExpandingHeaderButton(
            label = stringResource(R.string.tv_header_settings),
            onClick = { onItem(HeaderItem.Settings) },
            modifier = Modifier.headerItem(focus, HeaderItem.Settings, enabled),
        ) { HeaderGlyph(GLYPH_SETTINGS) }
        BellButton(
            badge = badge,
            onClick = { onItem(HeaderItem.Notifications) },
            modifier = Modifier.headerItem(focus, HeaderItem.Notifications, enabled),
        )
    }
}

private fun Modifier.headerItem(focus: HeaderFocus, item: HeaderItem, enabled: () -> Boolean): Modifier = this
    .focusProperties { canFocus = enabled() }
    .focusRequester(focus.requesterFor(item))
    .onFocusChanged { if (it.isFocused) focus.item = item }

@Composable
private fun HeaderGroup(content: @Composable RowScope.() -> Unit) {
    GlassBox(
        look = LocalTvAppearance.current.glass.thickLook(RoundedCornerShape(TvTokens.Size.HeaderGroup.radius)),
        reach = GlassReach.Backdrop,
    ) {
        Row(
            modifier = Modifier.padding(TvTokens.Size.HeaderGroup.padding),
            horizontalArrangement = Arrangement.spacedBy(TvTokens.Header.groupItemGap),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

@Composable
private fun HeaderSurface(
    onClick: () -> Unit,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(TvTokens.Size.HeaderButton.h),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(TvTokens.Size.HeaderButton.radius)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = containerColor,
            contentColor = contentColor,
            focusedContainerColor = TvTokens.Focus.Control.fill,
            focusedContentColor = TvTokens.Focus.Control.content,
            pressedContainerColor = TvTokens.Focus.Control.fill,
            pressedContentColor = TvTokens.Focus.Control.content,
        ),
        // No focus growth: the pill sits in a glass group with HeaderGroup.padding around it, and
        // on a wide label even Control.SCALE breaks out of the glass (seen on a TCL); in the
        // header, focus is the fill alone.
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f, pressedScale = 1f),
        interactionSource = interactionSource,
        content = content,
    )
}

// Google TV's rule: with focus in the header only the focused item draws a fill, so the active tab
// drops its pill to accent text and two fills never stand side by side.
@Composable
private fun HeaderTab(
    label: String,
    active: Boolean,
    focusInHeader: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = LocalAccentRoles.current
    val pill = active && !focusInHeader
    HeaderSurface(
        onClick = onClick,
        modifier = modifier.semantics { selected = active },
        containerColor = if (pill) accent.container else Color.Transparent,
        contentColor = when {
            pill -> accent.onContainer
            active -> accent.eyebrow
            else -> TvTokens.Colors.textSecondary
        },
    ) {
        PillText(
            text = label,
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = TvTokens.Size.HeaderButton.tabPaddingH),
            style = TvTokens.Type.tab.spec.toTextStyle(),
        )
    }
}

// An icon in the bar is only an icon until focus lands on it, then it spells out its label. A badge
// stands outside the surface, which clips its content to the round outline; once focused it moves
// into the pill beside the label, in the pill's inks, rather than sit on its fill.
@Composable
internal fun ExpandingHeaderButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    description: String = label,
    badge: NotificationBadge? = null,
    leading: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val reducedMotion = currentReducedMotion
    val expand = TvTokens.Motion.focusExpand.moveSpec<IntSize>(reducedMotion)
    Box {
        HeaderSurface(
            onClick = onClick,
            containerColor = Color.Transparent,
            contentColor = TvTokens.Colors.textOnBackdrop,
            modifier = modifier.semantics { contentDescription = description },
            interactionSource = interactionSource,
        ) {
            Row(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .then(if (reducedMotion) Modifier else Modifier.animateContentSize(expand)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                leading()
                if (focused) {
                    Spacer(Modifier.width(TvTokens.Header.labelGap))
                    PillText(
                        text = label,
                        modifier = Modifier.clearAndSetSemantics {},
                        style = TvTokens.Type.tab.spec.toTextStyle(),
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (badge != null) {
                        Spacer(Modifier.width(TvTokens.Header.labelGap))
                        HeaderBadge(
                            badge,
                            look = TvTokens.Header.badgeInline,
                            fill = TvTokens.Focus.Control.content,
                            ink = TvTokens.Focus.Control.fill,
                        )
                    }
                    Spacer(Modifier.width(TvTokens.Size.HeaderButton.tabPaddingH))
                }
            }
        }
        if (badge != null && !focused) {
            val accent = LocalAccentRoles.current
            // Anchored to the collapsed button, not to this box, which still spans the pill while
            // it shrinks back.
            Box(Modifier.size(TvTokens.Size.HeaderButton.h), contentAlignment = Alignment.TopEnd) {
                HeaderBadge(
                    badge,
                    look = TvTokens.Header.badgeCorner,
                    fill = accent.accent,
                    ink = accent.onAccent,
                    modifier = Modifier.padding(top = TvTokens.Header.badgeTop, end = TvTokens.Header.badgeEnd),
                )
            }
        }
    }
}

@Composable
internal fun HeaderGlyph(glyph: String) {
    Box(modifier = Modifier.size(TvTokens.Size.HeaderButton.h), contentAlignment = Alignment.Center) {
        GlyphIcon(name = glyph, size = TvTokens.Header.glyph, tint = LocalContentColor.current)
    }
}

// Returns with the Home Assistant integration (with androidx.compose.ui.draw.alpha imported again):
// its place in the bar drawn dimmed, never taking focus.
// @Composable
// private fun UnavailableHeaderGlyph(glyph: String, description: String) {
//     Box(
//         modifier = Modifier
//             .size(TvTokens.Size.HeaderButton.h)
//             .alpha(TvTokens.Focus.DISABLED_OPACITY),
//         contentAlignment = Alignment.Center,
//     ) {
//         GlyphIcon(
//             name = glyph,
//             size = TvTokens.Header.glyph,
//             tint = TvTokens.Colors.textSecondary,
//             contentDescription = description,
//         )
//     }
// }

private const val GLYPH_PROFILE = "account"
private const val GLYPH_SEARCH = "magnify"
private const val GLYPH_SETTINGS = "cog-outline"
// private const val GLYPH_HOME_ASSISTANT = "home-assistant"
