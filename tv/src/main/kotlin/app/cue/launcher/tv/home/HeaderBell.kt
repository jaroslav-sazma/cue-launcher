package app.cue.launcher.tv.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import app.cue.launcher.designsystem.toTextStyle
import app.cue.launcher.tv.R
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.notifications.NotificationBadge

@Composable
internal fun BellButton(badge: NotificationBadge?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.tv_header_notifications)
    ExpandingHeaderButton(
        label = label,
        description = badge?.let {
            pluralStringResource(R.plurals.tv_header_notifications_count, it.count, label, it.count)
        } ?: label,
        onClick = onClick,
        modifier = modifier,
        badge = badge,
    ) { HeaderGlyph(GLYPH_NOTIFICATIONS) }
}

@Composable
internal fun HeaderBadge(
    badge: NotificationBadge,
    look: TvTokens.Header.Badge,
    fill: Color,
    ink: Color,
    modifier: Modifier = Modifier,
) {
    val count = if (badge.more) {
        stringResource(R.string.tv_header_notifications_more, badge.shown)
    } else {
        badge.shown.toString()
    }
    Box(
        modifier = modifier
            .clearAndSetSemantics {}
            .height(look.h)
            .widthIn(min = look.h)
            .background(fill, CircleShape)
            .padding(horizontal = look.paddingH),
        contentAlignment = Alignment.Center,
    ) {
        PillText(text = count, style = look.type.spec.toTextStyle(ink))
    }
}

private const val GLYPH_NOTIFICATIONS = "bell-outline"
