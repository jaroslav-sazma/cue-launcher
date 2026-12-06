package app.cue.launcher.tv.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.tv.material3.Text
import app.cue.launcher.designsystem.toTextStyle
import app.cue.launcher.tv.LocalAccentRoles
import app.cue.launcher.tv.LocalTvAppearance
import app.cue.launcher.tv.TvTokens

@Immutable
data class HeroContent(
    val kicker: String,
    val title: String,
    val meta: List<String>,
    val hints: List<HeroHint>,
)

@Immutable
data class HeroHint(val key: String, val label: String)

@Composable
internal fun Hero(content: HeroContent?, modifier: Modifier = Modifier) {
    if (content == null) return
    val locale = LocalConfiguration.current.locales[0]
    Column(
        modifier = modifier
            .padding(start = TvTokens.Layout.Safe.horizontal)
            .width(TvTokens.Hero.width),
        verticalArrangement = Arrangement.spacedBy(TvTokens.Hero.gap),
    ) {
        val eyebrow = TvTokens.Type.eyebrow
        Text(
            text = if (eyebrow.uppercase) content.kicker.uppercase(locale) else content.kicker,
            style = eyebrow.spec.toTextStyle(LocalAccentRoles.current.eyebrow),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = content.title,
            style = TvTokens.Type.displayHero.spec.toTextStyle(TvTokens.Colors.textPrimary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (content.meta.isNotEmpty()) HeroMeta(content.meta)
        Spacer(Modifier.height(TvTokens.Hero.hintTop - TvTokens.Hero.gap))
        Row(horizontalArrangement = Arrangement.spacedBy(TvTokens.Hero.hintGap)) {
            content.hints.forEach { KeyHint(it.key, it.label) }
        }
    }
}

@Composable
private fun HeroMeta(parts: List<String>) {
    val text = buildAnnotatedString {
        parts.forEachIndexed { index, part ->
            if (index > 0) withStyle(SpanStyle(color = TvTokens.Colors.metaDot)) { append(META_SEPARATOR) }
            append(part)
        }
    }
    Text(
        text = text,
        style = TvTokens.Type.metaHero.spec.toTextStyle(TvTokens.Colors.textSecondary),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun KeyHint(key: String, label: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(TvTokens.Hero.hintKeyGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val shape = CircleShape
        val glass = LocalTvAppearance.current.glass
        Box(
            modifier = Modifier
                .height(TvTokens.Size.KeyHint.h)
                .defaultMinSize(minWidth = TvTokens.Size.KeyHint.minW)
                .background(glass.thick, shape)
                .border(TvTokens.Material.Thick.edgeWidth, glass.thickEdge, shape)
                .padding(horizontal = TvTokens.Hero.hintKeyPaddingH),
            contentAlignment = Alignment.Center,
        ) {
            PillText(text = key, style = TvTokens.Hero.hintKey.spec.toTextStyle(TvTokens.Colors.textPrimary))
        }
        PillText(text = label, style = TvTokens.Type.label.spec.toTextStyle(TvTokens.Colors.textSecondary))
    }
}

private const val META_SEPARATOR = " · "
