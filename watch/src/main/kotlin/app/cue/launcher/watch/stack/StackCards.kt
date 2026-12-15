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
import kotlinx.coroutines.withContext

// The stack as it stands, again whenever the phone sends a content and whenever an entry's validity
// starts or ends. Collected only while the screen is started: the wait for the next boundary is
// this flow's own and ends with the collection. select picks what of the content to show. It never
// waits for a glyph: a cell draws a placeholder until its own is traced (rememberGlyph).
@OptIn(ExperimentalCoroutinesApi::class)
fun stackCards(
    store: WatchContentStore,
    select: (WatchContent?) -> WatchContent? = { it },
): Flow<List<StackCard>> =
    store.contents().transformLatest { stored ->
        val content = select(stored)
        while (true) {
            val now = System.currentTimeMillis()
            emit(stackAt(content, now))
            val next = nextChangeAfter(content, now) ?: break
            delay(next - now)
        }
    }.flowOn(Dispatchers.Default)

// The stored stack's glyphs, traced from the top down at the size the list draws each one, while the
// phone is asked and the launch animation runs, so most cells find theirs ready. The content is read,
// and parsed when the process holds none, on the tracing thread itself, at its background priority.
suspend fun traceStackGlyphs(store: WatchContentStore, context: Context) {
    val cards = withContext(GlyphVectors.tracing) { stackAt(store.contentNow(), System.currentTimeMillis()) }
    cards.flatMap { it.drawnGlyphs() }.forEach { (glyphs, size) -> GlyphVectors.traced(context, glyphs, size) }
}

suspend fun traceLiveGlyphs(context: Context, reply: WatchHaReply) {
    reply.cards.flatMap { it.items }.filter { it.glyphs.isNotEmpty() }.forEach { item ->
        GlyphVectors.traced(context, item.glyphs, Tokens.Watch.glyph)
        GlyphVectors.traced(context, item.glyphs, Tokens.Watch.glyphSmall)
    }
}

fun cellGlyphSize(button: StackButton): Dp = if (button.label == null) Tokens.Watch.glyph else Tokens.Watch.glyphSmall

private fun StackCard.drawnGlyphs(): List<Pair<List<String>, Dp>> =
    listOfNotNull(loneButton?.let { it.glyphs to Tokens.Watch.glyph }) +
        iconButtons.takeIf { loneButton == null }.orEmpty().map { it.glyphs to cellGlyphSize(it) }
