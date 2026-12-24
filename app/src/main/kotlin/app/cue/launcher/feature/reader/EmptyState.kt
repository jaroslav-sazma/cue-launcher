package app.cue.launcher.feature.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.Tokens

// On its side a phone has too little height for the column, so a hero's two buttons go side by side.
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun EmptyState(
    glyph: String,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    hero: Boolean = false,
    buttons: (@Composable (Modifier) -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val compact = isCompactHeight()
    val large = hero && !compact
    val gap = if (compact) Tokens.Reader.cardGap else Tokens.Reader.emptySpacing
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .widthIn(max = Tokens.Reader.contentMaxWidth)
                .padding(
                    horizontal = Tokens.Reader.emptyPadding,
                    vertical = if (compact) Tokens.Reader.emptySpacing else Tokens.Reader.emptyPadding,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            if (large) {
                EmptyShape(glyph)
            } else {
                GlyphIcon(name = glyph, size = Tokens.Reader.emptyGlyph, tint = scheme.onSurfaceVariant)
            }
            Text(
                text = title,
                style = if (large) type.headlineMediumEmphasized else type.titleLarge,
                color = scheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Text(
                text = body,
                style = if (large) type.bodyLarge else type.bodyMedium,
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            buttons?.let { content ->
                if (compact) {
                    Row(
                        modifier = Modifier.width(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(gap),
                    ) { content(Modifier.weight(1f)) }
                } else {
                    Column(
                        modifier = Modifier
                            .width(IntrinsicSize.Max)
                            .padding(top = gap),
                        verticalArrangement = Arrangement.spacedBy(gap),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) { content(Modifier.fillMaxWidth()) }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EmptyShape(glyph: String) {
    val shape = MaterialShapes.Cookie9Sided.toShape()
    Box(
        modifier = Modifier
            .size(Tokens.Reader.emptyShape)
            .background(MaterialTheme.colorScheme.primaryContainer, shape)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        GlyphIcon(
            name = glyph,
            size = Tokens.Reader.emptyShapeGlyph,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}
