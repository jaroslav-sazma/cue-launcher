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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.tv.material3.Text
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.toTextStyle
import app.cue.launcher.tv.LocalAccentRoles
import app.cue.launcher.tv.R
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.settings.NEWS_ALL_GENRES

// The settings' own choice, also while a scene's genre stands over it.
@Composable
internal fun genreLabel(genres: NewsGenres): String {
    val default = genres.baseDefault?.let { id -> genres.choices.firstOrNull { it.id == id }?.name }
        ?: stringResource(R.string.tv_settings_genre_all)
    return if (genres.stored == null) stringResource(R.string.tv_settings_genre_default, default) else default
}

// The default genre (01-UX-CHOVANI.md §8): every genre the cards carry, with how many carry it, and
// all genres first. Focus starts on the current default; choosing one stores it for this profile,
// drops the row's own choice so the row shows it, and goes back.
@Composable
internal fun ColumnScope.GenrePage(state: TvHomeState, first: FocusRequester) {
    val genres = state.newsGenres
    val current = genres.baseDefault ?: NEWS_ALL_GENRES
    PanelHeader(stringResource(R.string.tv_settings_news), stringResource(R.string.tv_settings_genre))
    PanelList {
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .panelListRoom()
                .verticalScroll(rememberScrollState())
                .padding(panelListPadding),
            verticalArrangement = Arrangement.spacedBy(TvTokens.Panel.itemGap),
        ) {
            GenreRow(
                label = stringResource(R.string.tv_settings_genre_all),
                count = genres.total,
                current = current == NEWS_ALL_GENRES,
                onClick = { state.chooseGenre(NEWS_ALL_GENRES) },
                modifier = if (current == NEWS_ALL_GENRES) Modifier.focusRequester(first) else Modifier,
            )
            genres.choices.forEach { choice ->
                GenreRow(
                    label = choice.name,
                    count = choice.count,
                    current = current == choice.id,
                    onClick = { state.chooseGenre(choice.id) },
                    modifier = if (current == choice.id) Modifier.focusRequester(first) else Modifier,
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
private fun GenreRow(label: String, count: Int, current: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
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
            Text(
                text = count.toString(),
                style = TvTokens.Settings.supporting.spec.toTextStyle(
                    if (focused) TvTokens.Focus.Control.content else TvTokens.Colors.textTertiary,
                ),
                maxLines = 1,
            )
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

@Composable
internal fun GenreSettingsRow(state: TvHomeState, offered: Boolean, modifier: Modifier = Modifier) {
    if (offered) {
        SettingsRow(
            label = stringResource(R.string.tv_settings_genre),
            supporting = genreSupporting(state),
            onClick = { state.showSettingsPage(SettingsPage.Genre) },
            modifier = modifier,
        )
    } else {
        // Shown, not offered: without a key there is no News row to filter. Drawn as the header
        // draws Home Assistant.
        PanelItemFrame(selected = false, modifier = Modifier.alpha(TvTokens.Focus.DISABLED_OPACITY), tall = true) {
            RowTexts(
                label = stringResource(R.string.tv_settings_genre),
                supporting = stringResource(R.string.tv_settings_genre_needs_key),
                selected = false,
            )
        }
    }
}

@Composable
private fun genreSupporting(state: TvHomeState): String {
    // While a scene's genre stands over it, the row says whose; the settings' own is on the page.
    val scene = state.scenes.winner?.takeIf { state.sceneNewsGenre != null }
    return if (scene == null) {
        genreLabel(state.newsGenres)
    } else {
        stringResource(R.string.tv_settings_genre_scene, scene.name)
    }
}

private const val GLYPH_CHECK = "check"
