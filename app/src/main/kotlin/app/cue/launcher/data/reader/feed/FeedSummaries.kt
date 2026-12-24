package app.cue.launcher.data.reader.feed

// A summary every item repeats says nothing (a link site's "Comments"). Decided over the whole
// document, before any item is cut, so the same document always gives the same list.
object FeedSummaries {

    fun withoutShared(items: List<ParsedItem>): List<ParsedItem> {
        val summaries = items.mapNotNull { it.summary }
        val shared = summaries.size >= MIN_SHARING && summaries.all { it == summaries.first() }
        return if (shared) items.map { if (it.summary == null) it else it.copy(summary = null) } else items
    }

    const val MIN_SHARING = 2
}
