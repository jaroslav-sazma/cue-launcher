package app.cue.launcher.watch.widget

import android.app.PendingIntent
import android.content.Context
import androidx.compose.remote.creation.compose.action.RemoteAction
import androidx.compose.remote.creation.compose.action.rememberPendingIntentAction
import androidx.compose.remote.creation.compose.capture.RemoteImageVector
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteArrangement
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteRow
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.RemoteVisibility
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.clip
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.fillMaxWidth
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.modifier.visibility
import androidx.compose.remote.creation.compose.shapes.RemoteCircleShape
import androidx.compose.remote.creation.compose.state.RemoteBoolean
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemoteDp
import androidx.compose.remote.creation.compose.state.RemoteEnum
import androidx.compose.remote.creation.compose.state.RemoteInt
import androidx.compose.remote.creation.compose.state.RemoteString
import androidx.compose.remote.creation.compose.state.rb
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.ri
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.text.RemoteTextAlign
import androidx.compose.remote.creation.compose.text.RemoteTextOverflow
import androidx.compose.runtime.Composable
import androidx.wear.compose.remote.material3.RemoteIcon
import androidx.wear.compose.remote.material3.RemoteMaterialTheme
import androidx.wear.compose.remote.material3.RemoteText
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.watch.stack.StackLaunch
import app.cue.launcher.watch.stack.WidgetPlan

// A launcher's tile: the first card's glyph and name and the count of the others, drawn only; the
// one target that opens the app at its first card, where everything is acted on, is the document's
// background (CueWidget). The document fills the container: the host lays the content out inside
// its own padding, clear of the container's rounded corners.
@RemoteComposable
@Composable
internal fun WidgetBody(context: Context, face: WidgetFace, size: WidgetSize, texts: WidgetTexts) {
    when (face) {
        WidgetFace.Offline -> Notice(context, OFFLINE_GLYPH, texts.phoneAway, size, texts)
        is WidgetFace.Notice -> Notice(context, noticeGlyph(face.status), texts.notice(face.status), size, texts)
        is WidgetFace.Stack -> StackFace(context, face.plan, size, texts)
    }
}

// What the tile shown says, for the one target: the expressions of the host's clock that pick the
// tile, built again here, where the background is.
internal fun faceDescription(face: WidgetFace, texts: WidgetTexts): RemoteString = when (face) {
    WidgetFace.Offline -> texts.phoneAway.rs
    is WidgetFace.Notice -> texts.notice(face.status).rs
    is WidgetFace.Stack -> {
        val holding = StackHolding(face.plan, texts)
        face.plan.shown.indices.reversed().fold(holding.more.describe("${texts.name}, ${texts.empty}")) { rest, index ->
            holding.holds[index].select(holding.more.describe(face.plan.shown[index].card.title), rest)
        }
    }
}

// The host shows the first candidate whose window holds, and counts the rest that hold beside it;
// both are expressions of the host's clock, evaluated there as time passes, and a plan that switches
// nothing reads no clock at all.
private class StackHolding(plan: WidgetPlan, texts: WidgetTexts) {
    private val elapsed = if (plan.timed) hostElapsed(plan.renderMinute) else null
    val holds = plan.shown.map { holds(it.window, elapsed) }
    val any = holds.fold(false.rb) { any, holds -> any or holds }
    private val counted = plan.counted.fold(0.ri) { sum, window -> sum + holds(window, elapsed).toRemoteInt() }
    val more = MoreState(counted - any.toRemoteInt(), texts)
}

@RemoteComposable
@Composable
private fun StackFace(context: Context, plan: WidgetPlan, size: WidgetSize, texts: WidgetTexts) {
    val holding = StackHolding(plan, texts)
    RemoteBox(modifier = RemoteModifier.fillMaxSize()) {
        var before: RemoteBoolean = false.rb
        plan.shown.forEachIndexed { index, planned ->
            val top = holding.holds[index] and before.not()
            before = before or holding.holds[index]
            val card = planned.card
            Tile(
                glyph = cardGlyph(context, card, size),
                tint = semanticColor(card.semantic),
                name = card.title,
                nameColor = RemoteMaterialTheme.colorScheme.onSurface,
                size = size,
                more = holding.more,
                modifier = RemoteModifier.shownWhile(top),
            )
        }
        Tile(
            glyph = markOf(),
            tint = RemoteMaterialTheme.colorScheme.primary,
            name = texts.empty,
            nameColor = RemoteMaterialTheme.colorScheme.onSurfaceVariant,
            size = size,
            more = holding.more,
            modifier = RemoteModifier.shownWhile(holding.any.not()),
        )
    }
}

// The glyph and the name, in a row in the small container and stacked in every other, with the count
// at the end in a column the content gives up only while it shows.
@Suppress("LongParameterList")
@RemoteComposable
@Composable
private fun Tile(
    glyph: RemoteImageVector?,
    tint: RemoteColor,
    name: String,
    nameColor: RemoteColor,
    size: WidgetSize,
    more: MoreState,
    modifier: RemoteModifier,
) {
    RemoteBox(
        modifier = modifier.fillMaxSize(),
        contentAlignment = RemoteAlignment.CenterEnd,
    ) {
        val content = RemoteModifier.fillMaxSize().padding(end = moreReserve(more))
        val icon: @Composable () -> Unit = {
            glyph?.let { RemoteIcon(imageVector = it, contentDescription = null, tint = tint) }
        }
        if (size == WidgetSize.COMPACT) {
            RemoteRow(modifier = content, verticalAlignment = RemoteAlignment.CenterVertically) {
                icon()
                Name(name, nameColor, lines = 1, RemoteModifier.weight(1f.rf).padding(start = Tokens.Watch.gap.rdp))
            }
        } else {
            val spaced = RemoteArrangement.spacedBy(Tokens.Watch.gap.rdp, RemoteAlignment.CenterVertically)
            RemoteColumn(content, verticalArrangement = spaced, horizontalAlignment = RemoteAlignment.Start) {
                icon()
                Name(name, nameColor, lines = 2, RemoteModifier.fillMaxWidth())
            }
        }
        MoreBadge(more)
    }
}

@RemoteComposable
@Composable
private fun Name(name: String, color: RemoteColor, lines: Int, modifier: RemoteModifier) {
    RemoteText(
        text = name.rs,
        modifier = modifier,
        color = color,
        style = RemoteMaterialTheme.typography.titleMedium,
        textAlign = RemoteTextAlign.Left,
        maxLines = lines,
        overflow = RemoteTextOverflow.Ellipsis,
    )
}

@RemoteComposable
@Composable
private fun MoreBadge(more: MoreState) {
    val scheme = RemoteMaterialTheme.colorScheme
    RemoteBox(
        modifier = RemoteModifier
            .shownWhile(more.any)
            .size(Tokens.Watch.moreBadge.rdp)
            .clip(RemoteCircleShape)
            .background(scheme.primaryContainer),
        contentAlignment = RemoteAlignment.Center,
    ) {
        RemoteText(
            text = more.label,
            color = scheme.onPrimaryContainer,
            style = RemoteMaterialTheme.typography.labelMedium,
            maxLines = 1,
        )
    }
}

// In place of any scenario: no phone in range, or none whose Cue: speaks this watch's protocol. The
// tap opens the app, which offers the install or the update.
@RemoteComposable
@Composable
private fun Notice(
    context: Context,
    glyph: String,
    text: String,
    size: WidgetSize,
    texts: WidgetTexts,
) {
    Tile(
        glyph = glyphOf(context, listOf(glyph), glyphSize(size)),
        tint = RemoteMaterialTheme.colorScheme.primary,
        name = text,
        nameColor = RemoteMaterialTheme.colorScheme.onSurfaceVariant,
        size = size,
        more = MoreState(0.ri, texts),
        modifier = RemoteModifier,
    )
}

internal class MoreState(count: RemoteInt, texts: WidgetTexts) {
    val any: RemoteBoolean = count.isGreaterThanOrEqualTo(1.ri)
    private val spoken: RemoteString = texts.morePrefix.rs + count.toRemoteString() + texts.moreSuffix.rs
    val label: RemoteString = "+".rs + count.toRemoteString()

    fun describe(what: String): RemoteString = any.select("$what, ".rs + spoken, what.rs)
}

private fun moreReserve(more: MoreState): RemoteDp = Tokens.Watch.moreColumn.rdp * more.any.toRemoteInt()

// The RemoteEnum holds the ordinal, not the player's visibility value; the overload taking that value
// as a RemoteInt is restricted since Remote Compose alpha26.
private fun RemoteModifier.shownWhile(shown: RemoteBoolean): RemoteModifier = visibility(
    RemoteEnum(
        shown.select(RemoteVisibility.Visible.ordinal.ri, RemoteVisibility.Gone.ordinal.ri),
        RemoteVisibility.entries,
    ),
)

@Composable
internal fun openAction(): RemoteAction = rememberPendingIntentAction { context ->
    PendingIntent.getActivity(
        context,
        0,
        StackLaunch.intent(context),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}
