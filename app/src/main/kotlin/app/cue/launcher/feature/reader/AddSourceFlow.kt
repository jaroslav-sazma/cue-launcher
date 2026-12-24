package app.cue.launcher.feature.reader

import app.cue.launcher.data.reader.ReaderAddressProblem
import app.cue.launcher.data.reader.html.FeedLink
import app.cue.launcher.data.reader.icons.IconOwner
import app.cue.launcher.data.reader.load.AddResult
import app.cue.launcher.data.reader.net.FetchError
import app.cue.launcher.data.reader.sources.SourceProbe
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.coroutines.cancellation.CancellationException

sealed interface AddNotice {

    data class Problem(val problem: ReaderAddressProblem) : AddNotice

    data class Error(val error: FetchError, val code: Int?) : AddNotice

    data object Known : AddNotice

    data object Full : AddNotice
}

sealed interface AddStep {

    data class Edit(val notice: AddNotice? = null) : AddStep

    // Waiting for the address; the step it came from is where a cancelled look goes back to.
    data class Looking(val back: AddStep) : AddStep

    // A feed and its preview. Back goes to the page that listed it, when it came from one.
    data class Preview(val feed: SourceProbe.Feed, val page: Choose? = null) : AddStep

    data class Choose(val page: SourceProbe.Page, val notice: AddNotice? = null) : AddStep

    data class NoFeed(val page: SourceProbe.Page) : AddStep

    data class Adding(val preview: Preview) : AddStep

    data class Added(val feedId: Long, val title: String) : AddStep
}

interface AddSourceActions {

    fun onInput(text: String)

    fun onPaste()

    fun onSubmit()

    fun onChoose(link: FeedLink)

    fun onConfirm()

    fun onBack()

    fun onClose()

    fun onAddAsTab()
}

class AddSourceFlow(
    private val probe: suspend (String) -> SourceProbe,
    private val add: suspend (SourceProbe.Feed) -> AddResult,
) {

    private val mutableStep = MutableStateFlow<AddStep>(AddStep.Edit())

    val step: StateFlow<AddStep> = mutableStep.asStateFlow()

    suspend fun submit(input: String) = look(input, AddStep.Edit())

    suspend fun choose(link: FeedLink) {
        val from = mutableStep.value as? AddStep.Choose ?: return
        look(link.url, from.copy(notice = null))
    }

    // A cancelled or failed write gives the preview back, so the sheet is not left adding.
    @Suppress("TooGenericExceptionCaught")
    suspend fun confirm() {
        val preview = mutableStep.value as? AddStep.Preview ?: return
        mutableStep.value = AddStep.Adding(preview)
        mutableStep.value = try {
            when (val result = add(preview.feed)) {
                is AddResult.Added -> AddStep.Added(result.feedId, preview.feed.title)
                is AddResult.Known -> AddStep.Edit(AddNotice.Known)
                AddResult.Full -> AddStep.Edit(AddNotice.Full)
            }
        } catch (e: RuntimeException) {
            mutableStep.value = preview
            throw e
        }
    }

    fun back() {
        mutableStep.value = when (val step = mutableStep.value) {
            is AddStep.Preview -> step.page ?: AddStep.Edit()
            is AddStep.Looking -> step.back
            else -> AddStep.Edit()
        }
    }

    // A look the screen's stop cut short is no failure: the sheet goes back to where it was before it,
    // whichever of the look's fetches the stop came in.
    private suspend fun look(input: String, from: AddStep) {
        mutableStep.value = AddStep.Looking(from)
        mutableStep.value = try {
            stepOf(probe(input), from)
        } catch (e: CancellationException) {
            mutableStep.value = from
            throw e
        }
    }

    private suspend fun stepOf(result: SourceProbe, from: AddStep): AddStep {
        val notice = noticeOf(result)
        return when {
            notice != null && from is AddStep.Choose -> from.copy(notice = notice)
            notice != null -> AddStep.Edit(notice)
            result is SourceProbe.Feed -> AddStep.Preview(result, from as? AddStep.Choose)
            result is SourceProbe.Page && result.feeds.isEmpty() -> AddStep.NoFeed(result)
            // One feed is offered at once, as its preview, whose back then goes to the address.
            result is SourceProbe.Page && result.feeds.size == 1 ->
                when (val only = stepOf(probe(result.feeds.single().url), AddStep.Choose(result))) {
                    is AddStep.Preview -> only.copy(page = null)
                    else -> only
                }
            result is SourceProbe.Page -> AddStep.Choose(result)
            else -> AddStep.Edit()
        }
    }

    private fun noticeOf(result: SourceProbe): AddNotice? = when (result) {
        is SourceProbe.Invalid -> AddNotice.Problem(result.problem)
        is SourceProbe.Known -> AddNotice.Known
        is SourceProbe.Failed -> AddNotice.Error(result.error, result.code)
        is SourceProbe.Feed, is SourceProbe.Page -> null
    }

    companion object {
        fun canSubmit(input: String): Boolean = input.isNotBlank()
    }
}

class SiteMark(val owner: IconOwner?, val monogram: String)

data class SheetSite(val host: String, val url: String?)

// The sheet never asks for an icon: the site has one only when a source or a tab of the same site has
// it stored already, and is a monogram otherwise. The same address comes before the same host, so of
// two sites on one host the right one wins wherever a source's site address is that address.
object SheetIcons {

    fun siteOf(step: AddStep): SheetSite? = when (step) {
        is AddStep.Preview -> siteOf(step.feed)
        is AddStep.Adding -> siteOf(step.preview.feed)
        is AddStep.Choose -> siteOf(step.page.url)
        is AddStep.NoFeed -> siteOf(step.page.url)
        is AddStep.Edit, is AddStep.Looking, is AddStep.Added -> null
    }

    private fun siteOf(feed: SourceProbe.Feed): SheetSite? =
        (SourceLabel.hostOf(feed.siteUrl) ?: SourceLabel.hostOf(feed.url))?.let { SheetSite(it, feed.siteUrl) }

    private fun siteOf(url: String): SheetSite? = SourceLabel.hostOf(url)?.let { SheetSite(it, url) }

    fun ownerOf(site: SheetSite, sources: List<SourceItem>, tabs: List<WebTabUi>, stored: Set<IconOwner>): IconOwner? {
        val exact = site.url?.let { url ->
            sources.asSequence().filter { it.siteUrl == url }.map { IconOwner.Feed(it.feedId) } +
                tabs.asSequence().filter { it.url == url }.map { IconOwner.Tab(it.id) }
        }.orEmpty()
        val feeds = sources.asSequence().filter { it.label.host == site.host }.map { IconOwner.Feed(it.feedId) }
        val sites = tabs.asSequence().filter { it.host == site.host }.map { IconOwner.Tab(it.id) }
        return (exact + feeds + sites).firstOrNull { it in stored }
    }
}
