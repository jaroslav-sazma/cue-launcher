package app.cue.launcher.tv.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.tv.LocalAccentRoles
import app.cue.launcher.tv.R
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.news.CatalogCountry
import app.cue.launcher.tv.news.NewsCatalog
import app.cue.launcher.tv.news.newsCatalogOf
import app.cue.launcher.tv.news.systemTvCountry
import app.cue.launcher.tv.settings.TvSettingsRepository
import java.text.Collator
import java.util.IllformedLocaleException
import java.util.Locale

@Immutable
data class CountryChoice(val code: String, val name: String)

// The countries to choose from, named in the screen's language and in its alphabetical order.
fun countryChoicesOf(codes: Collection<String>, language: Locale): List<CountryChoice> {
    val collator = Collator.getInstance(language)
    return codes.map { CountryChoice(it, countryName(it, language)) }
        .sortedWith(compareBy(collator) { it.name })
}

// A code the platform cannot name is shown as itself.
fun countryName(code: String, language: Locale): String = try {
    Locale.Builder().setRegion(code.uppercase(Locale.ROOT)).build().getDisplayCountry(language)
        .ifBlank { code.uppercase(Locale.ROOT) }
} catch (_: IllformedLocaleException) {
    code.uppercase(Locale.ROOT)
}

// The catalogue country as the settings resolve it against the TV's. Trap: with a language of its own
// set for the launcher in the TV's app settings, its configuration need not change with the system
// locale, so the TV's country is read again at every start too (startedAt), as after a visit to the
// TV's settings.
@Composable
internal fun rememberNewsCatalog(settings: TvSettingsRepository, startedAt: Long): NewsCatalog? {
    val stored by settings.newsCountrySettings.collectAsStateWithLifecycle(null)
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val tvCountry = remember(configuration, context, startedAt) { systemTvCountry(context) }
    return remember(stored, tvCountry) { stored?.let { newsCatalogOf(it, tvCountry) } }
}

// What the settings' row says: greyed without a usable key, like the genre, since the list of
// countries comes with the key; then waiting for that list, asking for a choice, or the country.
sealed interface CountryRowState {
    data object NeedsKey : CountryRowState

    data object Loading : CountryRowState

    data object Choose : CountryRowState

    data class Country(val code: String, val byTv: Boolean) : CountryRowState
}

internal fun countryRowStateOf(keyUsable: Boolean, catalog: NewsCatalog?): CountryRowState {
    if (!keyUsable) return CountryRowState.NeedsKey
    return when (val resolution = catalog?.resolution) {
        null, is CatalogCountry.Pending -> CountryRowState.Loading
        CatalogCountry.NeedsChoice -> CountryRowState.Choose
        is CatalogCountry.Resolved -> CountryRowState.Country(resolution.code, byTv = !resolution.chosen)
    }
}

@Composable
internal fun CountrySettingsRow(state: TvHomeState, modifier: Modifier = Modifier) {
    val language = LocalConfiguration.current.locales[0]
    val row = countryRowStateOf(state.hasNewsKey == true, state.newsCatalog)
    if (row != CountryRowState.NeedsKey) {
        SettingsRow(
            label = stringResource(R.string.tv_settings_country),
            supporting = when (row) {
                CountryRowState.Choose -> stringResource(R.string.tv_settings_country_choose)
                is CountryRowState.Country -> countryName(row.code, language).let { name ->
                    if (row.byTv) stringResource(R.string.tv_settings_country_by_tv, name) else name
                }
                else -> stringResource(R.string.tv_settings_country_loading)
            },
            onClick = state::openCountryPage,
            modifier = modifier,
        )
    } else {
        PanelItemFrame(selected = false, modifier = Modifier.alpha(TvTokens.Focus.DISABLED_OPACITY), tall = true) {
            RowTexts(
                label = stringResource(R.string.tv_settings_country),
                supporting = stringResource(R.string.tv_settings_genre_needs_key),
                selected = false,
            )
        }
    }
}

// The catalogue country (Settings → Catalogue country): the TV's own first, where the API covers it,
// then every country it covers in alphabetical order. Focus starts on the current one.
@Composable
internal fun ColumnScope.CountryPage(state: TvHomeState, first: FocusRequester) {
    val catalog = state.newsCatalog
    val language = LocalConfiguration.current.locales[0]
    val supported = catalog?.supported.orEmpty()
    val choices = remember(supported, language) { countryChoicesOf(supported, language) }
    val tvCountry = catalog?.tvCountry?.takeIf { it in supported }
    val resolution = catalog?.resolution as? CatalogCountry.Resolved
    val current = when {
        resolution == null -> null
        resolution.chosen -> resolution.code
        else -> FOLLOW_TV
    }
    val focused = current ?: tvCountry?.let { FOLLOW_TV } ?: choices.firstOrNull()?.code
    PanelHeader(stringResource(R.string.tv_settings_news), stringResource(R.string.tv_settings_country))
    PanelList {
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .panelListRoom()
                .verticalScroll(rememberScrollState())
                .padding(panelListPadding),
            verticalArrangement = Arrangement.spacedBy(TvTokens.Panel.itemGap),
        ) {
            if (tvCountry != null) {
                CountryRow(
                    label = stringResource(R.string.tv_settings_country_follow_tv, countryName(tvCountry, language)),
                    current = current == FOLLOW_TV,
                    onClick = { state.chooseCountry(null) },
                    modifier = if (focused == FOLLOW_TV) Modifier.focusRequester(first) else Modifier,
                )
            }
            choices.forEach { choice ->
                CountryRow(
                    label = choice.name,
                    current = current == choice.code,
                    onClick = { state.chooseCountry(choice.code) },
                    modifier = if (focused == choice.code) Modifier.focusRequester(first) else Modifier,
                )
            }
        }
    }
    SettingsRow(
        label = stringResource(R.string.tv_settings_back),
        onClick = { state.showSettingsPage(SettingsPage.Main) },
    )
}

@Composable
private fun CountryRow(label: String, current: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    PanelItemFrame(
        selected = focused,
        modifier = modifier
            .semantics { selected = current }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PanelItemLabel(label, focused, Modifier.weight(1f))
            if (current) {
                GlyphIcon(
                    name = GLYPH_CHECK,
                    modifier = Modifier.padding(start = TvTokens.Settings.swatchGap),
                    size = TvTokens.Settings.swatchCheck,
                    tint = if (focused) TvTokens.Focus.Control.content else LocalAccentRoles.current.eyebrow,
                )
            }
        }
    }
}

// No country code has this form.
private const val FOLLOW_TV = "*tv"
private const val GLYPH_CHECK = "check"
