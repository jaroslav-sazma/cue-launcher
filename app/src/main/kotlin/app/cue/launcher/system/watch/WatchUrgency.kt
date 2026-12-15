package app.cue.launcher.system.watch

import app.cue.launcher.wearcontract.WatchContent
import app.cue.launcher.wearcontract.WatchContentItem
import app.cue.launcher.wearcontract.WatchOpenHint
import app.cue.launcher.wearcontract.WearCodec
import app.cue.launcher.wearcontract.widgetSignature

// Whether a put has to wake the watch: what its widget draws of the content, against what the phone
// kept of the last put (WatchPut.drawn).
internal object WatchUrgency {

    // A non-urgent put may wait up to half an hour for the Data Layer's next sync.
    const val DETAIL_MILLIS = 30 * 60_000L

    // Unknown, as from a build that kept nothing of it, is anew.
    fun drawsAnew(content: WatchContent, last: WatchPut?): Boolean {
        val before = last?.drawn?.let { WearCodec.decode(WatchContent.serializer(), it.encodeToByteArray()) }
        return before == null || !drawsAlike(before, content)
    }

    // What the widget draws of the two contents at the later one's moment: each entry within the
    // shorter plan, and of those starting within DETAIL_MILLIS what they show. An end at either
    // horizon reads as none, as the shorter plan stops there.
    fun drawsAlike(before: WatchContent, after: WatchContent): Boolean {
        val now = after.generatedAt
        val within = minOf(before.horizonEnd, after.horizonEnd) - now
        if (within <= 0) return false
        return before.widgetSignature(now, within, DETAIL_MILLIS) == after.widgetSignature(now, within, DETAIL_MILLIS)
    }

    // Only what widgetSignature reads, so the phone keeps no text of a card, and of a place to walk
    // to only that there is one.
    fun drawnPart(content: WatchContent): WatchContent = content.copy(
        entries = content.entries.map { entry ->
            entry.copy(
                text = null,
                text2 = null,
                progress = null,
                items = entry.items.map { item ->
                    WatchContentItem(
                        index = item.index,
                        glyphs = item.glyphs,
                        enabled = item.enabled,
                        run = item.run,
                        open = item.open?.walkUri?.let { WatchOpenHint(walkUri = "") },
                    )
                },
            )
        },
    )

    fun encodedDrawn(content: WatchContent): String =
        WearCodec.encode(WatchContent.serializer(), drawnPart(content)).decodeToString()
}
