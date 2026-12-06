package app.cue.launcher.feature.settings.tv

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cue.launcher.R
import app.cue.launcher.data.scenario.Condition
import app.cue.launcher.data.scenario.TV_NEWS_ALL_GENRES
import app.cue.launcher.data.scenario.TV_ROW_CONTINUE
import app.cue.launcher.data.scenario.TV_ROW_INPUTS
import app.cue.launcher.data.scenario.TV_ROW_NEWS
import app.cue.launcher.data.scenario.Scene
import app.cue.launcher.data.tv.TvConfig
import app.cue.launcher.data.tv.TvState
import app.cue.launcher.designsystem.DetailPaneScaffold
import app.cue.launcher.designsystem.GLYPH_DELETE
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.Message
import app.cue.launcher.designsystem.ModalSheet
import app.cue.launcher.designsystem.Note
import app.cue.launcher.designsystem.SectionLabel
import app.cue.launcher.designsystem.SheetConfirmButton
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.designsystem.rememberExpandedSheetState
import app.cue.launcher.engine.SystemState
import app.cue.launcher.engine.SystemStateSource
import app.cue.launcher.feature.scenarios.builder.ConditionCatalog
import app.cue.launcher.feature.scenarios.builder.ConditionSheetContent
import app.cue.launcher.feature.scenarios.builder.ConditionStep
import app.cue.launcher.feature.scenarios.builder.ConnectedChoice
import app.cue.launcher.feature.scenarios.builder.ConnectedChoiceRow
import app.cue.launcher.feature.scenarios.builder.FallbackTexts
import app.cue.launcher.feature.scenarios.builder.ScenarioDraft
import app.cue.launcher.feature.scenarios.builder.TV_CONDITION_CATALOG
import app.cue.launcher.feature.scenarios.builder.draftName
import app.cue.launcher.feature.scenarios.builder.nameSuggestion
import app.cue.launcher.feature.scenarios.builder.newCondition
import app.cue.launcher.feature.scenarios.builder.newScenarioId
import app.cue.launcher.feature.scenarios.builder.priorityError
import app.cue.launcher.feature.scenarios.builder.priorityErrorText
import app.cue.launcher.feature.scenarios.builder.rememberRequirementResolver
import app.cue.launcher.feature.settings.SettingsLinkRow
import app.cue.launcher.feature.settings.SettingsSwitchRow
import kotlinx.coroutines.launch

private sealed interface SceneSheet {
    data object Catalog : SceneSheet

    data class Settings(val condition: Condition, val index: Int?) : SceneSheet
}

// A TV scene in the phone's scenario builder: its condition step, restricted to what a TV measures,
// and the look the scene gives the TV, offered from what the TV said it has. Saving stores the scene
// in the phone's copy of the profile; Save to TV carries it over.
@Composable
internal fun TvSceneScreen(
    pairId: String,
    sceneId: String?,
    systemState: SystemStateSource,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val management = rememberTvManagement()
    val scope = rememberCoroutineScope()
    val tvs by management.tvs.collectAsStateWithLifecycle(initialValue = null)
    val tv = tvs?.firstOrNull { it.pairId == pairId }
    val config = tv?.config
    if (tvs != null && config == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    config ?: return
    val existing = sceneId?.let { id -> config.sceneEntries.firstOrNull { it.id == id }?.scene }
    val id = remember { sceneId ?: newScenarioId() }
    val store: (((TvConfig) -> TvConfig)) -> Unit = { change ->
        scope.launch {
            management.edit(pairId, change)
            onClose()
        }
    }
    SceneEditor(
        title = stringResource(if (sceneId == null) R.string.tv_scene_title_new else R.string.tv_scene_title_edit),
        subtitle = stringResource(R.string.tv_where, tv.tvName, tv.profileName),
        initial = existing,
        tvState = tv.stateOrNull,
        systemState = systemState,
        onSave = { scene -> store { it.withScene(scene.copy(id = id)) } },
        onDelete = if (sceneId == null) null else ({ store { it.withoutScene(id) } }),
        onClose = onClose,
        modifier = modifier,
    )
}

@Suppress("LongParameterList")
@Composable
private fun SceneEditor(
    title: String,
    subtitle: String,
    initial: Scene?,
    tvState: TvState?,
    systemState: SystemStateSource,
    onSave: (Scene) -> Unit,
    onDelete: (() -> Unit)?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var draft by remember { mutableStateOf(initial?.let(::tvSceneDraftOf) ?: TvSceneDraft()) }
    val suggestion = if (draft.conditions.fallback) {
        stringResource(R.string.tv_scene_fallback_name)
    } else {
        nameSuggestion(draft.conditions)
    }
    val name = draftName(draft.conditions, suggestion)
    val scene = sceneOf(draft, initial?.id ?: DRAFT_ID, name)
    var confirmDelete by remember { mutableStateOf(false) }

    DetailPaneScaffold(
        title = title,
        subtitle = subtitle,
        onBack = onClose,
        modifier = modifier,
        actions = { if (onDelete != null) DeleteAction(onClick = { confirmDelete = true }) },
        bottomBar = {
            Column(modifier = Modifier.padding(Tokens.Settings.surfacePadding)) {
                if (scene == null) Message(text = stringResource(R.string.tv_scene_incomplete))
                SheetConfirmButton(
                    label = stringResource(R.string.tv_scene_save),
                    onClick = scene?.let { ready -> { onSave(ready) } },
                )
            }
        },
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Tokens.Settings.rowGap),
        ) {
            SceneBasics(draft = draft, suggestion = suggestion, onChange = { draft = it })
            SceneConditions(draft = draft, systemState = systemState, onChange = { draft = it })
            ScenePriority(draft = draft, onChange = { draft = it })
            SceneLook(look = draft.look, state = tvState, onChange = { draft = draft.copy(look = it) })
            Note(text = stringResource(R.string.tv_scene_saved_note))
        }
    }
    if (confirmDelete && onDelete != null) {
        TvConfirmDialog(
            title = stringResource(R.string.tv_scene_delete),
            text = stringResource(R.string.tv_scene_delete_detail, initial?.name ?: name),
            confirm = stringResource(R.string.tv_scene_delete),
            onConfirm = {
                confirmDelete = false
                onDelete()
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
private fun DeleteAction(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        GlyphIcon(
            name = GLYPH_DELETE,
            size = Tokens.Settings.glyph,
            tint = LocalContentColor.current,
            contentDescription = stringResource(R.string.tv_scene_delete),
        )
    }
}

@Composable
private fun SceneBasics(draft: TvSceneDraft, suggestion: String, onChange: (TvSceneDraft) -> Unit) {
    OutlinedTextField(
        value = draft.conditions.name,
        onValueChange = { onChange(draft.copy(conditions = draft.conditions.copy(name = it.take(MAX_NAME_CHARS)))) },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Tokens.Settings.surfacePadding),
        label = { Text(text = stringResource(R.string.tv_scene_name)) },
        placeholder = { Text(text = suggestion) },
        singleLine = true,
    )
    SettingsSwitchRow(
        label = stringResource(R.string.tv_scene_enabled),
        detail = stringResource(R.string.tv_scene_enabled_detail),
        checked = draft.conditions.enabled,
        onCheckedChange = { onChange(draft.copy(conditions = draft.conditions.copy(enabled = it))) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SceneConditions(draft: TvSceneDraft, systemState: SystemStateSource, onChange: (TvSceneDraft) -> Unit) {
    val permissions = rememberRequirementResolver {}
    val state by remember(systemState, permissions.tick) { systemState.observeState() }
        .collectAsStateWithLifecycle(initialValue = SystemState())
    var sheet by remember { mutableStateOf<SceneSheet?>(null) }
    val conditions = draft.conditions
    val change = { next: ScenarioDraft -> onChange(draft.copy(conditions = next)) }

    Note(text = stringResource(R.string.tv_scene_conditions_note))
    ConditionStep(
        draft = conditions,
        state = state,
        onAdd = { sheet = SceneSheet.Catalog },
        onEdit = { index -> sheet = SceneSheet.Settings(conditions.conditions[index], index) },
        onDelete = { index -> change(conditions.withoutConditionAt(index)) },
        onFallback = {
            change(if (conditions.fallback) conditions.copy(fallback = false) else conditions.asFallback())
        },
        onMatch = { change(conditions.withMatch(it)) },
        fallbackTexts = TV_FALLBACK,
    )
    val open = sheet ?: return
    ModalSheet(onDismissRequest = { sheet = null }, sheetState = rememberExpandedSheetState()) {
        when (open) {
            SceneSheet.Catalog -> ConditionCatalog(
                draft = conditions,
                replacing = false,
                onReplacingChange = {},
                onPick = { type -> sheet = SceneSheet.Settings(newCondition(type), index = null) },
                onClose = { sheet = null },
                modifier = Modifier.imePadding(),
                types = TV_CONDITION_CATALOG,
            )
            is SceneSheet.Settings -> ConditionSheetContent(
                initial = open.condition,
                state = state,
                permissions = permissions,
                confirmLabel = if (open.index == null) {
                    R.string.builder_condition_confirm
                } else {
                    R.string.builder_condition_save
                },
                onConfirm = { condition ->
                    change(
                        if (open.index == null) {
                            conditions.withCondition(condition)
                        } else {
                            conditions.withConditionAt(open.index, condition)
                        },
                    )
                    sheet = null
                },
                onClose = { sheet = null },
                modifier = Modifier.imePadding(),
                onBack = if (open.index == null) ({ sheet = SceneSheet.Catalog }) else null,
            )
        }
    }
}

@Composable
private fun ScenePriority(draft: TvSceneDraft, onChange: (TvSceneDraft) -> Unit) {
    val text = draft.conditions.priorityText
    val error = priorityError(text)
    SectionLabel(title = stringResource(R.string.tv_scene_priority))
    OutlinedTextField(
        value = text,
        onValueChange = { onChange(draft.copy(conditions = draft.conditions.copy(priorityText = it))) },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Tokens.Settings.surfacePadding),
        isError = error != null,
        supportingText = error?.let { { Text(text = priorityErrorText(it)) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
    )
    Note(text = stringResource(R.string.tv_scene_priority_note))
}

// Each part of the look is left alone unless the scene changes it; what it leaves out stays as set
// on the TV.
@Composable
private fun SceneLook(look: TvLookDraft, state: TvState?, onChange: (TvLookDraft) -> Unit) {
    var choosingGenre by remember { mutableStateOf(false) }
    SectionLabel(title = stringResource(R.string.tv_scene_section_look))

    LookPart(title = R.string.tv_look_dock, set = look.dock != null, onSet = { on ->
        onChange(look.copy(dock = if (on) look.dock.orEmpty() else null))
    }) {
        TvDockEditor(dock = look.dock.orEmpty(), apps = state?.apps.orEmpty()) { onChange(look.copy(dock = it)) }
    }

    LookPart(title = R.string.tv_look_rows, set = look.rows != null, onSet = { on ->
        onChange(look.copy(rows = if (on) look.rows ?: ALL_ROWS else null))
    }) {
        RowChips(rows = look.rows.orEmpty(), onChange = { onChange(look.copy(rows = it)) })
    }

    val genres = listOf(TV_NEWS_ALL_GENRES to stringResource(R.string.tv_news_genre_all)) +
        state?.genres.orEmpty().map { it.id to it.name }
    LookPart(title = R.string.tv_look_genre, set = look.newsGenre != null, onSet = { on ->
        onChange(look.copy(newsGenre = if (on) look.newsGenre ?: TV_NEWS_ALL_GENRES else null))
    }) {
        SettingsLinkRow(
            label = stringResource(R.string.tv_look_genre),
            value = genres.firstOrNull { it.first == look.newsGenre }?.second ?: look.newsGenre,
            onClick = { choosingGenre = true },
        )
    }

    LookPart(title = R.string.tv_look_accent, set = look.accent != null, onSet = { on ->
        onChange(look.copy(accent = if (on) look.accent ?: state?.accents?.firstOrNull() else null))
    }) {
        TvAccentPalette(accents = state?.accents.orEmpty(), selected = look.accent) { onChange(look.copy(accent = it)) }
    }

    if (choosingGenre) {
        TvChoiceSheet(
            title = stringResource(R.string.tv_look_genre),
            options = genres,
            selected = look.newsGenre,
            onSelect = {
                choosingGenre = false
                onChange(look.copy(newsGenre = it))
            },
            onDismiss = { choosingGenre = false },
        )
    }
}

@Composable
private fun LookPart(title: Int, set: Boolean, onSet: (Boolean) -> Unit, content: @Composable () -> Unit) {
    Text(
        text = stringResource(title),
        modifier = Modifier.padding(horizontal = Tokens.Settings.screenPadding),
        style = androidx.compose.material3.MaterialTheme.typography.titleSmall,
    )
    ConnectedChoiceRow(
        options = listOf(
            ConnectedChoice(stringResource(R.string.tv_look_leave), selected = !set, onSelect = { onSet(false) }),
            ConnectedChoice(stringResource(R.string.tv_look_set), selected = set, onSelect = { onSet(true) }),
        ),
    )
    if (set) content()
}

@Composable
private fun RowChips(rows: List<String>, onChange: (List<String>) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = Tokens.Settings.surfacePadding),
        horizontalArrangement = Arrangement.spacedBy(Tokens.Scenarios.chipGap),
    ) {
        ROW_LABELS.forEach { (row, label) ->
            val selected = row in rows
            FilterChip(
                selected = selected,
                onClick = { onChange(if (selected) rows - row else ALL_ROWS.filter { it in rows || it == row }) },
                label = { Text(text = stringResource(label)) },
            )
        }
    }
}

private val TV_FALLBACK = FallbackTexts(
    empty = R.string.tv_scene_conditions_empty,
    title = R.string.tv_scene_fallback_title,
    detail = R.string.tv_scene_fallback_detail,
    detailLong = R.string.tv_scene_fallback_detail,
    note = R.string.tv_scene_fallback_note,
)

private val ALL_ROWS = listOf(TV_ROW_CONTINUE, TV_ROW_NEWS, TV_ROW_INPUTS)

private val ROW_LABELS = listOf(
    TV_ROW_CONTINUE to R.string.tv_row_continue,
    TV_ROW_NEWS to R.string.tv_row_news,
    TV_ROW_INPUTS to R.string.tv_row_inputs,
)

private const val MAX_NAME_CHARS = 100

// A stand-in until the save gives a new scene its id; any non-blank id checks the same.
private const val DRAFT_ID = "new"
