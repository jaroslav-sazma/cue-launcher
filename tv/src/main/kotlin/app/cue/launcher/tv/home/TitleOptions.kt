package app.cue.launcher.tv.home

import androidx.annotation.StringRes
import androidx.compose.runtime.Stable
import app.cue.launcher.tv.R
import app.cue.launcher.tv.continuewatching.ContinueItem
import app.cue.launcher.tv.news.NewsItem

// withService labels take the service's name as their argument.
enum class TitleOption(@param:StringRes val label: Int, val withService: Boolean = false) {
    Resume(R.string.tv_option_resume),
    OnlyService(R.string.tv_option_only_service, withService = true),
    OpenApp(R.string.tv_option_open_app, withService = true),
    HideContinue(R.string.tv_option_hide_continue),
    OpenIn(R.string.tv_option_open_in, withService = true),
    HideTitle(R.string.tv_option_hide_title),
    GenreFilter(R.string.tv_option_genre_filter),
    Cancel(R.string.tv_cancel),
}

// The title a long press came from: a Continue card, or a news poster in Home's News row
// (discoverRow null) or in one of Discover's rows.
sealed interface TitleOrigin {
    val key: String
    val service: String

    data class Continue(val item: ContinueItem) : TitleOrigin {
        override val key: String get() = item.key
        override val service: String get() = item.serviceLabel ?: item.packageName
    }

    data class News(val item: NewsItem, val discoverRow: String?) : TitleOrigin {
        override val key: String get() = item.key
        override val service: String get() = item.serviceName
    }
}

// 01-UX-CHOVANI.md §5.2, §5.4 and §6; Discover has no row filter, so no genre filter either. The
// last item is always Cancel (§8).
fun titleOptionsFor(origin: TitleOrigin): List<TitleOption> = when (origin) {
    is TitleOrigin.Continue -> listOf(
        TitleOption.Resume,
        TitleOption.OnlyService,
        TitleOption.OpenApp,
        TitleOption.HideContinue,
        TitleOption.Cancel,
    )
    is TitleOrigin.News -> listOfNotNull(
        TitleOption.OpenIn,
        TitleOption.HideTitle,
        TitleOption.GenreFilter.takeIf { origin.discoverRow == null },
        TitleOption.Cancel,
    )
}

@Stable
internal class TitleOptionsRequest(val origin: TitleOrigin, val options: List<TitleOption>, val title: String)
