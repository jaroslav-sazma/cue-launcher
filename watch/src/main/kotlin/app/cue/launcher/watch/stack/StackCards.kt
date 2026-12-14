package app.cue.launcher.watch.stack

import android.content.Context
import androidx.compose.ui.unit.Dp
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.watch.datalayer.WatchContentStore
import app.cue.launcher.watch.glyph.GlyphVectors
import app.cue.launcher.wearcontract.WatchContent
import app.cue.launcher.wearcontract.WatchHaReply
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transformLatest

// The stack as it stands, again whenever the phone sends a content and whenever an entry's validity
// starts or ends. Collected only while the screen is started: the wait for the next boundary is
// this flow's own and ends with the collection. select picks what of the content to show.
@OptIn(ExperimentalCoroutinesApi::class)
fun stackCards(
    store: WatchContentStore,
    context: Context,
    select: (WatchContent?) -> WatchContent? = { it },
): Flow<List<StackCard>> =
    store.contents().transformLatest { stored ->
        val content = select(stored)
        while (true) {
            val now = System.currentTimeMillis()
            val cards = stackAt(content, now)
            // Traced off the main thread at the size the list draws each one, so the screen finds
            // every glyph ready.
            cards.flatMap { it.drawnGlyphs() }.forEach { (glyphs, size) -> GlyphVectors.firstOf(context, glyphs, size) }
            emit(cards)
            val next = nextChangeAfter(content, now) ?: break
            delay(next - now)
        }
    }.flowOn(Dispatchers.Default)

fun traceLiveGlyphs(context: Context, reply: WatchHaReply) {
    reply.cards.flatMap { it.items }.filter { it.glyphs.isNotEmpty() }.forEach { item ->
        GlyphVectors.firstOf(context, item.glyphs, Tokens.Watch.glyph)
        GlyphVectors.firstOf(context, item.glyphs, Tokens.Watch.glyphSmall)
    }
}

fun cellGlyphSize(button: StackButton): Dp = if (button.label == null) Tokens.Watch.glyph else Tokens.Watch.glyphSmall

private fun StackCard.drawnGlyphs(): List<Pair<List<String>, Dp>> =
    listOfNotNull(loneButton?.let { it.glyphs to Tokens.Watch.glyph }) +
        iconButtons.takeIf { loneButton == null }.orEmpty().map { it.glyphs to cellGlyphSize(it) }
