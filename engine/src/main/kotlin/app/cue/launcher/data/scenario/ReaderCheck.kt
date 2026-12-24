package app.cue.launcher.data.scenario

import app.cue.launcher.data.reader.ReaderAddress
import app.cue.launcher.data.reader.ReaderAddressProblem
import app.cue.launcher.data.reader.ReaderAddressResult
import app.cue.launcher.data.reader.ReaderConfig
import app.cue.launcher.data.reader.ReaderFeedConfig
import app.cue.launcher.data.reader.ReaderLimits
import app.cue.launcher.data.reader.ReaderTabConfig

sealed interface ReaderCheck {

    // Every address in the form the rule gives it, the host in ASCII, so the preview shows what the
    // reader will fetch and a look-alike Unicode host cannot hide behind its rendering.
    data class Valid(val reader: ReaderConfig) : ReaderCheck

    data class Invalid(val defect: ScenarioDefect) : ReaderCheck
}

// The reader's part is checked as a whole: its first defect refuses the whole configuration, named
// by its field, as a gesture's does.
fun checkReaderConfig(reader: ReaderConfig): ReaderCheck {
    val tooMany = when {
        reader.feeds.size > ReaderLimits.MAX_SOURCES ->
            ScenarioDefect.TooMany("$READER.feeds", ReaderLimits.MAX_SOURCES)
        reader.tabs.size > ReaderLimits.MAX_TABS -> ScenarioDefect.TooMany("$READER.tabs", ReaderLimits.MAX_TABS)
        else -> null
    }
    if (tooMany != null) return ReaderCheck.Invalid(tooMany)
    val checker = ReaderChecker()
    val feeds = reader.feeds.mapIndexed { index, feed -> checker.feed("$READER.feeds[$index]", feed) }
    val tabs = reader.tabs.mapIndexed { index, tab -> checker.tab("$READER.tabs[$index]", tab) }
    return checker.defect?.let(ReaderCheck::Invalid) ?: ReaderCheck.Valid(reader.copy(feeds = feeds, tabs = tabs))
}

// Keeps the first defect it meets; what it returns after one is never used.
private class ReaderChecker {

    var defect: ScenarioDefect? = null
        private set

    private val feeds = HashSet<String>()

    private val tabs = HashSet<String>()

    fun feed(field: String, feed: ReaderFeedConfig): ReaderFeedConfig {
        tooLong(
            listOf(
                Capped("$field.title", feed.title, ReaderLimits.TITLE_MAX),
                Capped("$field.name", feed.name, ReaderLimits.TITLE_MAX),
            ),
        ).firstOrNull()?.let(::found)
        return feed.copy(
            url = address("$field.url", feed.url, feeds),
            siteUrl = feed.siteUrl?.let { address("$field.siteUrl", it, null) },
        )
    }

    fun tab(field: String, tab: ReaderTabConfig): ReaderTabConfig {
        tooLong(listOf(Capped("$field.name", tab.name, ReaderLimits.TITLE_MAX))).firstOrNull()?.let(::found)
        return tab.copy(url = address("$field.url", tab.url, tabs))
    }

    private fun address(field: String, raw: String, seen: MutableSet<String>?): String =
        when (val result = ReaderAddress.check(raw)) {
            is ReaderAddressResult.Invalid -> {
                found(
                    if (result.problem == ReaderAddressProblem.TOO_LONG) {
                        ScenarioDefect.TooLong(field, ReaderAddress.MAX_LENGTH)
                    } else {
                        ScenarioDefect.InvalidAddress(field)
                    },
                )
                raw
            }
            is ReaderAddressResult.Valid -> {
                if (seen != null && !seen.add(result.url)) found(ScenarioDefect.DuplicateAddress(field))
                result.url
            }
        }

    private fun found(defect: ScenarioDefect) {
        if (this.defect == null) this.defect = defect
    }
}

private const val READER = "reader"
