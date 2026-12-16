package app.cue.launcher.feature.settings.tv

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import app.cue.launcher.R
import app.cue.launcher.data.scenario.Condition
import app.cue.launcher.data.tv.PairedTv
import app.cue.launcher.data.tv.TV_GENRE_ALL
import app.cue.launcher.data.tv.TvConfig
import app.cue.launcher.data.tv.TvConfigChecks
import app.cue.launcher.data.tv.TvSceneEntry
import app.cue.launcher.data.tv.TvState
import app.cue.launcher.designsystem.GLYPH_CHEVRON
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.Message
import app.cue.launcher.designsystem.Note
import app.cue.launcher.designsystem.RowText
import app.cue.launcher.designsystem.SectionLabel
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.designsystem.TonalRow
import app.cue.launcher.feature.scenarios.conditionsText
import app.cue.launcher.feature.settings.SettingsLinkRow
import app.cue.launcher.feature.settings.SettingsRow
import app.cue.launcher.feature.settings.SettingsSwitchRow
import app.cue.launcher.system.tvmanage.TvManualDuration
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun TvScenesSection(
    tv: PairedTv,
    config: TvConfig,
    onEdit: (String?) -> Unit,
    onActivate: (String) -> Unit,
    onSwitchOff: () -> Unit,
) {
    val state = tv.stateOrNull
    val onTv = remember(tv.base) { tv.baseConfig?.sceneEntries?.mapNotNull { it.id }?.toSet().orEmpty() }
    SectionLabel(title = stringResource(R.string.tv_section_scenes))
    val entries = config.sceneEntries
    if (entries.isEmpty()) Note(text = stringResource(R.string.tv_scenes_none))
    entries.forEach { entry ->
        TvSceneRow(
            entry = entry,
            onTv = entry.id in onTv,
            manualUntil = state?.manual?.takeIf { it.id == entry.id }?.let { it.until ?: UNTIL_OFF },
            tvName = tv.tvName,
            onEdit = { entry.id?.let(onEdit) },
            onActivate = { entry.id?.let(onActivate) },
            onSwitchOff = onSwitchOff,
        )
    }
    if (entries.size < TvConfigChecks.MAX_SCENES) {
        TonalRow(onClick = { onEdit(null) }) {
            RowText(title = stringResource(R.string.tv_scene_new), modifier = Modifier.weight(1f))
            GlyphIcon(name = GLYPH_CHEVRON, size = Tokens.Settings.glyph, tint = LocalContentColor.current)
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun TvSceneRow(
    entry: TvSceneEntry,
    onTv: Boolean,
    manualUntil: Long?,
    tvName: String,
    onEdit: () -> Unit,
    onActivate: () -> Unit,
    onSwitchOff: () -> Unit,
) {
    val scene = entry.scene
    if (scene == null) {
        TonalRow(onClick = null) {
            RowText(
                title = entry.id.orEmpty(),
                modifier = Modifier.weight(1f),
                detail = stringResource(R.string.tv_scene_unreadable),
            )
        }
        return
    }
    val summary = if (scene.conditions.isEmpty()) {
        stringResource(R.string.tv_scene_fallback_title)
    } else {
        conditionsText(scene.conditions, scene.match)
    }
    val detail = when {
        !onTv -> stringResource(R.string.tv_scene_not_on_tv)
        manualUntil == UNTIL_OFF -> stringResource(R.string.tv_scene_on)
        manualUntil != null -> stringResource(R.string.tv_scene_on_until, timeText(manualUntil))
        else -> summary
    }
    // The switch sits under the text: a TV's name can be long, and the row keeps its width for both.
    TonalRow(onClick = onEdit) {
        Column(modifier = Modifier.weight(1f)) {
            RowText(title = scene.name, detail = detail)
            val switchable = onTv && scene.conditions.any { it is Condition.Manual }
            when {
                manualUntil != null -> TextButton(onClick = onSwitchOff) {
                    Text(text = stringResource(R.string.tv_scene_switch_off))
                }
                switchable -> TextButton(onClick = onActivate) {
                    Text(
                        text = stringResource(R.string.tv_scene_activate, tvName),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        GlyphIcon(name = GLYPH_CHEVRON, size = Tokens.Settings.glyph, tint = LocalContentColor.current)
    }
}

@Composable
private fun timeText(millis: Long): String {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val pattern = DateFormat.getBestDateTimePattern(locale, if (DateFormat.is24HourFormat(context)) "Hm" else "hm")
    val at = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
    return DateTimeFormatter.ofPattern(pattern, locale).format(at)
}

@Composable
internal fun manualDurations(): List<Pair<TvManualDuration, String>> = listOf(
    TvManualDuration.ONE_HOUR to stringResource(R.string.tv_activate_hour),
    TvManualDuration.THREE_HOURS to stringResource(R.string.tv_activate_three),
    TvManualDuration.UNTIL_MIDNIGHT to stringResource(R.string.tv_activate_midnight),
    TvManualDuration.UNTIL_OFF to stringResource(R.string.tv_activate_off),
)

// The profile's own settings, which a scene's look stands in for while it holds.
@Composable
internal fun TvBaseSections(tv: PairedTv, config: TvConfig, actions: TvProfileActions) {
    val state = tv.stateOrNull
    SectionLabel(title = stringResource(R.string.tv_section_dock))
    Note(text = stringResource(if (config.dock == null) R.string.tv_dock_unset else R.string.tv_dock_note))
    TvDockEditor(dock = config.dock.orEmpty(), apps = state?.apps.orEmpty()) { dock ->
        actions.edit { it.copy(dock = dock) }
    }
    SectionLabel(title = stringResource(R.string.tv_section_look))
    TvAccentPalette(accents = state?.accents.orEmpty(), selected = config.accent) { hex ->
        actions.edit { it.copy(accent = hex) }
    }
    SettingsSwitchRow(
        label = stringResource(R.string.tv_rows_inputs),
        detail = stringResource(R.string.tv_rows_inputs_detail),
        checked = config.inputsRow,
        onCheckedChange = { on -> actions.edit { it.copy(inputsRow = on) } },
    )
    TvNewsSection(tv = tv, config = config, state = state, actions = actions)
}

@Composable
private fun TvNewsSection(tv: PairedTv, config: TvConfig, state: TvState?, actions: TvProfileActions) {
    var choosing by remember { mutableStateOf<NewsChoice?>(null) }
    val locale = LocalConfiguration.current.locales[0]
    SectionLabel(title = stringResource(R.string.tv_section_news))
    val genres = genreOptions(state)
    SettingsLinkRow(
        label = stringResource(R.string.tv_news_genre),
        value = genres.firstOrNull { it.first == config.genre }?.second ?: config.genre,
        onClick = { choosing = NewsChoice.GENRE },
    )
    val countries = countryOptions(state, config.country, locale)
    SettingsLinkRow(
        label = stringResource(R.string.tv_news_country),
        value = countries.firstOrNull { it.first == config.country }?.second,
        detail = state?.country?.applied?.let { code ->
            stringResource(R.string.tv_news_country_applied, countryName(code, locale))
        },
        onClick = { choosing = NewsChoice.COUNTRY },
    )
    TvNewsKey(tv = tv, config = config, actions = actions)
    when (choosing) {
        NewsChoice.GENRE -> TvChoiceSheet(
            title = stringResource(R.string.tv_news_genre),
            options = genres,
            selected = config.genre,
            onSelect = { genre ->
                choosing = null
                actions.edit { it.copy(genre = genre) }
            },
            onDismiss = { choosing = null },
        )
        NewsChoice.COUNTRY -> TvChoiceSheet(
            title = stringResource(R.string.tv_news_country),
            options = countries,
            selected = config.country,
            onSelect = { country ->
                choosing = null
                actions.edit { it.copy(country = country) }
            },
            onDismiss = { choosing = null },
        )
        null -> Unit
    }
}

private enum class NewsChoice { GENRE, COUNTRY }

@Composable
private fun genreOptions(state: TvState?): List<Pair<String?, String>> =
    listOf<Pair<String?, String>>(
        null to stringResource(R.string.tv_news_genre_default),
        TV_GENRE_ALL to stringResource(R.string.tv_news_genre_all),
    ) + state?.genres.orEmpty().map { it.id to it.name }

// The TV's own country first, then those its News key covers; without that list, only a choice made
// before is offered beside it.
@Composable
private fun countryOptions(state: TvState?, chosen: String?, locale: java.util.Locale): List<Pair<String?, String>> {
    val own = state?.country?.tv?.let { stringResource(R.string.tv_news_country_tv, countryName(it, locale)) }
        ?: stringResource(R.string.tv_news_country_tv_unknown)
    val codes = (state?.country?.supported ?: listOfNotNull(chosen)).sorted()
    return listOf<Pair<String?, String>>(null to own) + codes.map { it to countryName(it, locale) }
}

// The key goes to the TV and never comes back: the phone shows only what the TV says of the one it
// holds, and that a new one is waiting.
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TvNewsKey(tv: PairedTv, config: TvConfig, actions: TvProfileActions) {
    val scope = rememberCoroutineScope()
    val key = remember { TextFieldState() }
    var failed by remember { mutableStateOf(false) }
    val status = when {
        tv.newsKey != null -> stringResource(R.string.tv_news_key_pending)
        tv.removeKey -> stringResource(R.string.tv_news_key_remove_pending)
        else -> stringResource(keyStatusText(config.keyStatus))
    }
    SettingsRow(label = stringResource(R.string.tv_news_key), detail = status)
    OutlinedSecureTextField(
        state = key,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Tokens.Settings.surfacePadding),
        label = { Text(text = stringResource(R.string.tv_news_key_field)) },
        inputTransformation = NewsKeyInput,
    )
    Note(text = stringResource(R.string.tv_news_key_note))
    if (failed) Message(text = stringResource(R.string.tv_news_key_failed))
    Row(
        modifier = Modifier.padding(horizontal = Tokens.Settings.surfacePadding),
        horizontalArrangement = Arrangement.spacedBy(Tokens.Settings.fieldGap),
    ) {
        FilledTonalButton(
            onClick = {
                val typed = key.text.toString()
                scope.launch {
                    failed = !actions.management.setNewsKey(actions.pairId, typed)
                    if (!failed) key.clearText()
                }
            },
            shapes = ButtonDefaults.shapes(),
            enabled = key.text.isNotEmpty(),
        ) {
            Text(text = stringResource(R.string.tv_news_key_set))
        }
        if (config.keyStatus != app.cue.launcher.data.tv.TvKeyStatus.UNSET || tv.newsKey != null) {
            OutlinedButton(
                onClick = { scope.launch { actions.management.removeNewsKey(actions.pairId) } },
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(text = stringResource(R.string.tv_news_key_remove))
            }
        }
    }
}

// The TV refuses a key with anything but printable ASCII without spaces, which a header could not
// carry.
private object NewsKeyInput : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        val typed = toString()
        val cleaned = typed.filter { it in NEWS_KEY_CHARS }.take(MAX_KEY_CHARS)
        if (cleaned != typed) replace(0, typed.length, cleaned)
    }
}

private const val UNTIL_OFF = Long.MIN_VALUE
private const val MAX_KEY_CHARS = 200
private val NEWS_KEY_CHARS = '!'..'~'
