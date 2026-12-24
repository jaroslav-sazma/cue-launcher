package app.cue.launcher.data.reader

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

// A website's data is a whole registrable domain's (www.example.cz clears example.cz), so a tab
// removed or moved to another address takes it along only when no other tab is on that domain. The
// domain comes from the public suffix list, handed in: OkHttp's topPrivateDomain(), which reads it
// from the app's assets and so runs only on the phone.
object SiteData {

    fun clearsSite(removed: String, others: List<String>, registrable: (HttpUrl) -> String?): Boolean {
        val site = siteOf(removed, registrable) ?: return false
        return others.none { siteOf(it, registrable) == site }
    }

    // The tab's new address counts among the others: a move within the same website keeps its data.
    fun clearsOnEdit(before: String, after: String, others: List<String>, registrable: (HttpUrl) -> String?): Boolean =
        clearsSite(before, others + after, registrable)

    // A restore that drops tabs, by the same rule against the tabs it keeps; one address per site.
    fun clearedByRestore(dropped: List<String>, kept: List<String>, registrable: (HttpUrl) -> String?): List<String> =
        dropped.filter { clearsSite(it, kept, registrable) }.distinctBy { siteOf(it, registrable) }

    // An address without a known suffix, or written as an IP address, is its own site.
    fun siteOf(url: String, registrable: (HttpUrl) -> String?): String? =
        url.toHttpUrlOrNull()?.let { registrable(it) ?: it.host }
}
