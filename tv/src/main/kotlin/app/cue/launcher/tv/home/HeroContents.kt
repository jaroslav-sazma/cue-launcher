package app.cue.launcher.tv.home

import app.cue.launcher.tv.R
import app.cue.launcher.tv.apps.DockMove
import app.cue.launcher.tv.apps.TvApp
import app.cue.launcher.tv.continuewatching.TextResources
import app.cue.launcher.tv.continuewatching.heroMetaOf
import app.cue.launcher.tv.news.CatalogCountry
import app.cue.launcher.tv.news.NewsCatalog
import app.cue.launcher.tv.settings.NewsKeyStatus

// What the hero says about the item it describes (01-UX-CHOVANI.md §5.1): the anchor of the page
// shown, which stays put while focus is in the header; only its hints then speak of the header item.
// The dock has none, by the owner's choice; only a move in progress speaks there, since its keys are
// explained nowhere else. A hero that has nothing to say is not brought back for the header's hints:
// that would move the rows the header must leave as they are.
internal fun heroContentOf(state: TvHomeState, permanentlyDenied: Boolean, text: TextResources): HeroContent? {
    val content = when (state.page) {
        TvPage.Home -> homeHeroOf(state, permanentlyDenied, text)
        TvPage.Apps -> appsHeroOf(state.grid.rememberedKey, state.installed, state.baseDockOrder, text)
        TvPage.Discover ->
            discoverHeroOf(state.newsKeyStatus, state.discover.rows.isNotEmpty(), state.newsCatalog, text)
    }
    val item = state.header.item
    return when {
        !state.inHeader || item == null -> content
        // The panel the header opened takes every key; nothing the hero could offer answers them.
        state.panel != null -> content?.copy(hints = emptyList())
        // Without an anchor ↓ has nowhere to go back to, so it is not offered.
        else -> content?.copy(hints = headerHintsOf(item, state.page, text).take(if (state.anchor() == null) 1 else 2))
    }
}

internal fun headerHintsOf(item: HeaderItem, page: TvPage, text: TextResources): List<HeroHint> {
    val action = when (item) {
        HeaderItem.Profile -> text.string(R.string.tv_header_hint_profile)
        HeaderItem.Search -> text.string(R.string.tv_header_hint_search)
        is HeaderItem.Tab ->
            if (item.page == page) {
                text.string(R.string.tv_header_hint_top)
            } else {
                text.string(R.string.tv_header_hint_switch, text.string(item.page.label))
            }
        HeaderItem.Settings -> text.string(R.string.tv_header_hint_settings)
        HeaderItem.Notifications -> text.string(R.string.tv_header_hint_notifications)
    }
    return listOf(
        HeroHint(text.string(R.string.tv_hint_ok), action),
        HeroHint(text.string(R.string.tv_hint_down), text.string(R.string.tv_header_hint_anchor)),
    )
}

// Without a usable key Discover explains itself (01-UX-CHOVANI.md §2, §13); the button under it,
// which holds focus, says what OK does, so no hint repeats it. With rows the news detail speaks
// instead; with a key and nothing cached yet the page says so rather than show a spinner, and so it
// does while no catalogue country applies.
private fun discoverHeroOf(
    status: NewsKeyStatus?,
    hasRows: Boolean,
    catalog: NewsCatalog?,
    text: TextResources,
): HeroContent? {
    val (title, meta) = when {
        status == null || hasRows -> return null
        status == NewsKeyStatus.Unset -> R.string.tv_discover_no_key_title to R.string.tv_discover_no_key_meta
        status == NewsKeyStatus.Rejected -> R.string.tv_discover_key_rejected_title to R.string.tv_discover_reenter_meta
        status == NewsKeyStatus.Unreadable ->
            R.string.tv_discover_key_unreadable_title to R.string.tv_discover_reenter_meta
        catalog?.resolution == CatalogCountry.NeedsChoice ->
            R.string.tv_discover_no_country_title to R.string.tv_discover_no_country_meta
        else -> R.string.tv_discover_empty_title to R.string.tv_discover_empty_meta
    }
    return HeroContent(
        kicker = text.string(R.string.tv_header_discover),
        title = text.string(title),
        meta = listOf(text.string(meta)),
        hints = emptyList(),
    )
}

// Home's rows take the hero's room while it has nothing to say (the owner's call), so the layout
// follows the hero by construction; it does not depend on the page shown, so Home never moves while
// it is switching out. Null while the row is loading: nothing is known yet, so the layout stays put.
// In the News row the detail takes over (see TvHome), and the collapse stays where it was, so the way
// back to the dock ends where it began.
internal fun homeCollapsedOf(state: TvHomeState, permanentlyDenied: Boolean, text: TextResources): Boolean? = when {
    state.row.content == ContinueRowContent.Loading || state.homeArea == HomeArea.News -> null
    else -> homeHeroOf(state, permanentlyDenied, text) == null
}

private fun homeHeroOf(state: TvHomeState, permanentlyDenied: Boolean, text: TextResources): HeroContent? =
    when (state.homeArea) {
        HomeArea.Continue -> rowFilterHeroOf(state, FilterRow.Continue, text)
            ?: continueHeroOf(state.row, permanentlyDenied, text)
        HomeArea.Dock -> state.dock.move?.let { moveHeroOf(it, state.installed, text) } ?: baseDockHeroOf(state, text)
        HomeArea.News -> null
        HomeArea.Inputs -> inputsHeroOf(state.inputs, text)
    }

private fun continueHeroOf(row: ContinueRowState, permanentlyDenied: Boolean, text: TextResources): HeroContent? {
    val ok = text.string(R.string.tv_hint_ok)
    val onAccess = row.rememberedKey == ContinueRowContent.PERMISSION_KEY
    return when (val content = row.content) {
        is ContinueRowContent.Permission -> accessHeroOf(permanentlyDenied, text)
        is ContinueRowContent.Items if onAccess && content.access != null -> accessHeroOf(permanentlyDenied, text)
        is ContinueRowContent.Items -> row.rememberedItem?.let { item ->
            HeroContent(
                kicker = item.serviceLabel?.let { text.string(R.string.tv_continue_kicker_service, it) }
                    ?: text.string(R.string.tv_continue_kicker),
                title = item.title,
                meta = heroMetaOf(item, text),
                hints = listOf(
                    HeroHint(ok, text.string(R.string.tv_continue_hint_resume)),
                    HeroHint(text.string(R.string.tv_hint_hold_ok), text.string(R.string.tv_options)),
                ),
            )
        }.takeIf { content.items.isNotEmpty() }
        ContinueRowContent.Loading -> null
    }
}

private fun accessHeroOf(permanentlyDenied: Boolean, text: TextResources) = HeroContent(
    kicker = text.string(R.string.tv_continue_kicker),
    title = text.string(R.string.tv_continue_access_title),
    meta = listOf(
        text.string(if (permanentlyDenied) R.string.tv_continue_access_denied else R.string.tv_continue_access_meta),
    ),
    hints = listOf(
        HeroHint(
            text.string(R.string.tv_hint_ok),
            text.string(if (permanentlyDenied) R.string.tv_continue_hint_settings else R.string.tv_continue_hint_allow),
        ),
    ),
)

// The stored dock turned up under a scene's says so, since nothing else on the screen does.
private fun baseDockHeroOf(state: TvHomeState, text: TextResources): HeroContent? {
    val winner = state.scenes.winner?.takeIf { state.editingBaseDock && state.scenes.look?.dock != null }
    return winner?.let {
        HeroContent(
            kicker = text.string(R.string.tv_dock_base_kicker),
            title = text.string(R.string.tv_dock_base_title),
            meta = listOf(text.string(R.string.tv_dock_base_meta, it.name)),
            hints = listOf(HeroHint(text.string(R.string.tv_hint_hold_ok), text.string(R.string.tv_options))),
        )
    }
}

private fun moveHeroOf(move: DockMove, installed: Map<String, TvApp>, text: TextResources): HeroContent? =
    installed[move.packageName]?.let { app ->
        HeroContent(
            kicker = text.string(R.string.tv_dock_move_kicker),
            title = text.string(R.string.tv_dock_move_title, app.label),
            meta = listOf(text.string(R.string.tv_dock_move_meta)),
            hints = listOf(
                HeroHint(text.string(R.string.tv_hint_ok), text.string(R.string.tv_hint_save)),
                HeroHint(text.string(R.string.tv_hint_back), text.string(R.string.tv_cancel)),
            ),
        )
    }

private fun appsHeroOf(
    key: String?,
    installed: Map<String, TvApp>,
    dockOrder: List<String>,
    text: TextResources,
): HeroContent? {
    val ok = text.string(R.string.tv_hint_ok)
    val app = key?.let(installed::get)
    val inDock = key in dockOrder
    return when {
        key == APPS_SEARCH_KEY -> HeroContent(
            kicker = text.string(R.string.tv_apps_kicker),
            title = text.string(R.string.tv_apps_search),
            meta = listOf(text.string(R.string.tv_apps_search_meta)),
            hints = listOf(
                HeroHint(ok, text.string(R.string.tv_hint_open)),
                HeroHint(text.string(R.string.tv_hint_up), text.string(R.string.tv_apps_hint_back_to_grid)),
            ),
        )
        app == null -> null
        else -> HeroContent(
            kicker = text.string(R.string.tv_apps_kicker),
            title = app.label,
            meta = listOf(
                text.string(if (inDock) R.string.tv_apps_in_dock else R.string.tv_apps_not_in_dock),
            ),
            hints = listOf(
                HeroHint(ok, text.string(R.string.tv_hint_launch)),
                HeroHint(
                    text.string(R.string.tv_hint_hold_ok),
                    text.string(if (inDock) R.string.tv_option_remove_from_dock else R.string.tv_option_add_to_dock),
                ),
            ),
        )
    }
}
