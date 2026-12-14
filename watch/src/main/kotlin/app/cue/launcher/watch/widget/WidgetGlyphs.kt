package app.cue.launcher.watch.widget

import android.content.Context
import androidx.compose.remote.creation.compose.capture.RemoteImageVector
import androidx.compose.remote.creation.compose.capture.toRemoteImageVector
import androidx.compose.remote.creation.compose.capture.vectorResource
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.wear.compose.remote.material3.RemoteMaterialTheme
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.watch.R
import app.cue.launcher.watch.datalayer.PeerStatus
import app.cue.launcher.watch.glyph.GlyphVectors
import app.cue.launcher.watch.stack.StackCard
import app.cue.launcher.wearcontract.WatchSemantic

// The first item's glyph, as the phone sent it, or the Cue: mark for a card without items.
@Composable
internal fun cardGlyph(context: Context, card: StackCard, size: WidgetSize): RemoteImageVector? =
    card.buttons.firstOrNull()?.let { glyphOf(context, it.glyphs, glyphSize(size)) } ?: markOf()

internal fun glyphSize(size: WidgetSize): Dp =
    if (size == WidgetSize.COMPACT) Tokens.Watch.glyph else Tokens.Watch.glyphLarge

@Composable
internal fun markOf(): RemoteImageVector = RemoteImageVector.vectorResource(R.drawable.ic_cue_mark)

internal fun glyphOf(context: Context, names: List<String>, size: Dp): RemoteImageVector? =
    GlyphVectors.firstOf(context, names, size, forHost = true)?.toRemoteImageVector()

// As the stack's titles: a scenario without a semantic in the primary colour.
@Composable
internal fun semanticColor(semantic: WatchSemantic): RemoteColor = when (semantic) {
    WatchSemantic.UNSPECIFIED -> RemoteMaterialTheme.colorScheme.primary
    WatchSemantic.INFO -> RemoteMaterialTheme.colorScheme.secondary
    WatchSemantic.SAFE -> RemoteMaterialTheme.colorScheme.primary
    WatchSemantic.CAUTION -> RemoteMaterialTheme.colorScheme.tertiary
    WatchSemantic.DANGER -> RemoteMaterialTheme.colorScheme.error
}

internal fun noticeGlyph(status: PeerStatus): String =
    if (status == PeerStatus.APP_MISSING) INSTALL_GLYPH else UPDATE_GLYPH

internal const val OFFLINE_GLYPH = "cellphone-off"
private const val INSTALL_GLYPH = "cellphone-arrow-down"
private const val UPDATE_GLYPH = "update"
