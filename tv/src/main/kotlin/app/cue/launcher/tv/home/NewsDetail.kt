package app.cue.launcher.tv.home

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.tv.material3.Text
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.toTextStyle
import app.cue.launcher.tv.LocalAccentRoles
import app.cue.launcher.tv.R
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.continuewatching.TextResources
import app.cue.launcher.tv.news.NewsItem
import app.cue.launcher.tv.news.newsKickerOf
import app.cue.launcher.tv.news.newsMetaOf
import app.cue.launcher.tv.news.ratingText
import java.time.ZoneId
import java.util.Locale

// When and where the detail is read: its "added" counts calendar days, its rating has a decimal mark.
data class NewsNow(val millis: Long, val zone: ZoneId, val locale: Locale)

@Immutable
data class NewsDetailContent(
    val key: String,
    val kicker: String,
    val title: String,
    val meta: List<String>,
    val rating: String?,
    val description: String?,
    val hints: List<HeroHint>,
)

// The detail of the card in focus (01-UX-CHOVANI.md §5.4). On Home ↑ leads back to the dock, so the
// hint says so; on Discover ↑ is just the row above.
internal fun newsDetailOf(item: NewsItem, now: NewsNow, text: TextResources, onHome: Boolean): NewsDetailContent =
    NewsDetailContent(
        key = item.key,
        kicker = newsKickerOf(item, now.millis, now.zone, text),
        title = item.title,
        meta = newsMetaOf(item, text),
        rating = ratingText(item.rating, now.locale),
        description = item.overview,
        hints = listOfNotNull(
            HeroHint(text.string(R.string.tv_hint_ok), text.string(R.string.tv_news_hint_open, item.serviceName)),
            HeroHint(text.string(R.string.tv_hint_hold_ok), text.string(R.string.tv_options)),
            if (onHome) HeroHint(text.string(R.string.tv_hint_up), text.string(R.string.tv_news_hint_up)) else null,
        ),
    )

// The dwell (01-UX-CHOVANI.md §5.4): what the detail describes is known at once, but its description
// and its backdrop only after focus has rested on the card for the dwell; a card left before that
// never shows them. Plain state, so its transitions are testable without a clock.
@Stable
class NewsDwell {
    var key: String? by mutableStateOf(null)
        private set

    private var dwelled by mutableStateOf(false)

    // Focus came to rest on another card, or left the news (null).
    fun follow(next: String?) {
        if (next == key) return
        key = next
        dwelled = false
    }

    // The dwell ran out on this key; late news of a key focus already left changes nothing.
    fun elapsed(forKey: String) {
        if (forKey == key) dwelled = true
    }

    fun revealedFor(current: String?): Boolean = current != null && current == key && dwelled
}

@Composable
internal fun NewsDetail(content: NewsDetailContent, revealed: Boolean, modifier: Modifier = Modifier) {
    val locale = LocalConfiguration.current.locales[0]
    Column(
        modifier = modifier
            .padding(start = TvTokens.Layout.Safe.horizontal)
            .widthIn(max = TvTokens.NewsDetail.width),
        verticalArrangement = Arrangement.spacedBy(TvTokens.NewsDetail.gap),
    ) {
        val eyebrow = TvTokens.Type.eyebrow
        Text(
            text = if (eyebrow.uppercase) content.kicker.uppercase(locale) else content.kicker,
            style = eyebrow.spec.toTextStyle(LocalAccentRoles.current.eyebrow)
                .copy(lineHeight = TvTokens.NewsDetail.lineHeight),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val display = TvTokens.Type.displayNews
        Text(
            text = content.title,
            modifier = Modifier.widthIn(max = display.maxWidth),
            style = display.spec.toTextStyle(TvTokens.Colors.textPrimary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        NewsMeta(content.meta, content.rating)
        Description(content, revealed)
        Row(
            modifier = Modifier.padding(top = TvTokens.NewsDetail.hintTop),
            horizontalArrangement = Arrangement.spacedBy(TvTokens.Hero.hintGap),
        ) {
            content.hints.forEach { KeyHint(it.key, it.label) }
        }
    }
}

@Composable
private fun NewsMeta(parts: List<String>, rating: String?) {
    val style = TvTokens.Type.metaNews.spec.toTextStyle(TvTokens.Colors.textOnBackdrop)
        .copy(lineHeight = TvTokens.NewsDetail.lineHeight)
    Row(verticalAlignment = Alignment.CenterVertically) {
        val text = buildAnnotatedString {
            parts.forEachIndexed { index, part ->
                if (index > 0) withStyle(SpanStyle(color = TvTokens.Colors.metaDot)) { append(META_SEPARATOR) }
                append(part)
            }
            if (rating != null && parts.isNotEmpty()) {
                withStyle(SpanStyle(color = TvTokens.Colors.metaDot)) { append(META_SEPARATOR) }
            }
        }
        Text(
            text = text,
            modifier = Modifier.weight(1f, fill = false),
            style = style,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (rating != null) {
            GlyphIcon(name = GLYPH_STAR, size = TvTokens.NewsDetail.star, tint = LocalAccentRoles.current.accent)
            Spacer(Modifier.width(TvTokens.NewsDetail.starGap))
            Text(text = rating, style = style, maxLines = 1)
        }
    }
}

// Two grey lines stand in for the description until the dwell; a show without one leaves the room
// empty then. The room is always the description's full height, so the hints under it never move.
@Composable
private fun Description(content: NewsDetailContent, revealed: Boolean) {
    val role = TvTokens.Type.bodyDesc
    val spec = role.spec
    val lineHeight = if (spec.lineHeight.isEm) spec.size * spec.lineHeight.value else spec.lineHeight
    val room = with(LocalDensity.current) { (lineHeight * role.maxLines).toDp() }
    Crossfade(
        targetState = revealed,
        modifier = Modifier
            .padding(top = TvTokens.NewsDetail.descTop)
            .height(room),
        animationSpec = tween(TvTokens.Backdrop.FADE_MS),
        label = "newsDescription",
    ) { shown ->
        if (shown) {
            content.description?.let { description ->
                Text(
                    text = description,
                    // Unbounded, so a rounding short of the room never ellipsizes the last line.
                    modifier = Modifier
                        .widthIn(max = role.maxWidth)
                        .wrapContentHeight(align = Alignment.Top, unbounded = true),
                    style = role.spec.toTextStyle(TvTokens.Colors.textOnBackdrop),
                    maxLines = role.maxLines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            Column(
                modifier = Modifier.widthIn(max = role.maxWidth),
                verticalArrangement = Arrangement.spacedBy(TvTokens.NewsDetail.skeletonGap),
            ) {
                TvTokens.NewsDetail.skeletonWidths.forEach { width ->
                    Box(
                        Modifier
                            .fillMaxWidth(width)
                            .height(TvTokens.NewsDetail.skeletonBar)
                            .background(TvTokens.NewsDetail.skeletonTone, CircleShape),
                    )
                }
            }
        }
    }
}

private const val META_SEPARATOR = " · "
private const val GLYPH_STAR = "star"
