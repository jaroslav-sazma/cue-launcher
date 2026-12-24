package app.cue.launcher.feature.reader

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import app.cue.launcher.R
import app.cue.launcher.data.reader.icons.IconOwner
import app.cue.launcher.data.reader.tabs.TabAdd
import app.cue.launcher.data.reader.tabs.TabEdit
import app.cue.launcher.data.reader.tabs.TabRules
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.ModalSheet
import app.cue.launcher.designsystem.SheetConfirmButton
import app.cue.launcher.designsystem.SheetFrame
import app.cue.launcher.designsystem.SheetHeader
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.designsystem.rememberExpandedSheetState
import app.cue.launcher.designsystem.rememberSheetExit
import kotlinx.coroutines.launch

// Adding a tab only writes: its page's title and icon are read once it is in the bar, so nothing waits
// on the network here.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddTabSheet(tabs: TabsController, onDismiss: () -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    var notice by remember { mutableStateOf<TabNotice?>(null) }
    val sheet = rememberExpandedSheetState()
    val exit = rememberSheetExit(sheet, onDismiss)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val submit = {
        scope.launch {
            when (val result = tabs.add(input)) {
                is TabAdd.Added, is TabAdd.Known -> exit {}
                TabAdd.Full -> notice = TabNotice.Full
                is TabAdd.Invalid -> notice = TabNotice.Problem(result.problem)
                null -> Unit
            }
        }
        Unit
    }
    ModalSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        AddTabContent(
            input = input,
            notice = notice,
            onInput = {
                input = it
                notice = null
            },
            onPaste = { clipboardText(context)?.let { input = it } },
            onSubmit = submit,
            onClose = { exit {} },
        )
    }
}

@Composable
internal fun AddTabContent(
    input: String,
    notice: TabNotice?,
    onInput: (String) -> Unit,
    onPaste: () -> Unit,
    onSubmit: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SheetFrame(
        modifier = modifier,
        header = { SheetHeader(title = stringResource(R.string.reader_tab_add), onClose = onClose) },
        footer = {
            SheetConfirmButton(
                label = stringResource(R.string.reader_add),
                onClick = if (input.isNotBlank()) onSubmit else null,
            )
        },
    ) {
        TabAddressField(
            input = input,
            notice = notice,
            onInput = onInput,
            onPaste = onPaste,
            onGo = onSubmit,
            modifier = Modifier.padding(horizontal = Tokens.Reader.sheetPadding),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TabAddressField(
    input: String,
    notice: TabNotice?,
    onInput: (String) -> Unit,
    onPaste: (() -> Unit)?,
    onGo: () -> Unit,
    modifier: Modifier = Modifier,
    label: String = stringResource(R.string.reader_tab_address_label),
    hint: String? = stringResource(R.string.reader_tab_address_hint),
    focused: Boolean = true,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (focused) focus.requestFocus() }
    val supporting = notice?.let { tabNoticeText(it) } ?: hint
    OutlinedTextField(
        value = input,
        onValueChange = onInput,
        singleLine = true,
        label = { Text(label) },
        isError = notice != null,
        supportingText = supporting?.let { { Text(it) } },
        trailingIcon = onPaste?.let { paste ->
            {
                IconButton(onClick = paste, shapes = IconButtonDefaults.shapes()) {
                    GlyphIcon(
                        name = GLYPH_PASTE,
                        size = Tokens.Reader.glyph,
                        tint = LocalContentColor.current,
                        contentDescription = stringResource(R.string.reader_paste),
                    )
                }
            }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { if (input.isNotBlank()) onGo() }),
        modifier = modifier
            .fillMaxWidth()
            .focusRequester(focus),
    )
}

@Composable
private fun tabNoticeText(notice: TabNotice): String = when (notice) {
    is TabNotice.Problem -> addressProblemText(notice.problem)
    TabNotice.Known -> stringResource(R.string.reader_tab_known)
    TabNotice.Full -> pluralStringResource(R.plurals.reader_tabs_full, TabRules.MAX_TABS, TabRules.MAX_TABS)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditTabSheet(tab: WebTabUi, tabs: TabsController, onDismiss: () -> Unit) {
    var name by rememberSaveable(tab.id) { mutableStateOf(tab.custom.orEmpty()) }
    var input by rememberSaveable(tab.id) { mutableStateOf(tab.url) }
    var notice by remember { mutableStateOf<TabNotice?>(null) }
    val note by produceState<SiteDataNote?>(initialValue = null, tab.id) { value = tabs.removalNote(tab.id) }
    val sheet = rememberExpandedSheetState()
    val exit = rememberSheetExit(sheet, onDismiss)
    val scope = rememberCoroutineScope()
    val save = {
        scope.launch {
            when (val result = tabs.edit(tab.id, name, input)) {
                is TabEdit.Edited, TabEdit.Unchanged, TabEdit.Missing -> exit {}
                TabEdit.Known -> notice = TabNotice.Known
                is TabEdit.Invalid -> notice = TabNotice.Problem(result.problem)
                null -> Unit
            }
        }
        Unit
    }
    ModalSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        EditTabContent(
            tab = tab,
            name = name,
            input = input,
            notice = notice,
            clears = note == SiteDataNote.CLEARS,
            onName = { name = TabRules.fieldOf(it) },
            onInput = {
                input = it
                notice = null
            },
            onSave = save,
            onClose = { exit {} },
        )
    }
}

// The sentence about the website's data follows the rule of removing the tab.
@Suppress("LongParameterList")
@Composable
internal fun EditTabContent(
    tab: WebTabUi,
    name: String,
    input: String,
    notice: TabNotice?,
    clears: Boolean,
    onName: (String) -> Unit,
    onInput: (String) -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    SheetFrame(
        modifier = modifier,
        gap = Tokens.Reader.sheetGap,
        header = {
            SheetHeader(
                title = stringResource(R.string.reader_tab_edit),
                onClose = onClose,
                leading = {
                    SiteIcon(
                        owner = IconOwner.Tab(tab.id),
                        monogram = tab.monogram,
                        size = Tokens.Reader.sourceIcon,
                        request = false,
                    )
                },
            )
        },
        footer = {
            SheetConfirmButton(
                label = stringResource(R.string.reader_save),
                onClick = if (input.isNotBlank()) onSave else null,
            )
        },
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = onName,
            singleLine = true,
            label = { Text(stringResource(R.string.reader_tab_name_label)) },
            placeholder = { Text(tab.host) },
            supportingText = { Text(stringResource(R.string.reader_tab_name_hint, tab.host)) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Tokens.Reader.sheetPadding)
                .focusRequester(focus),
        )
        TabAddressField(
            input = input,
            notice = notice,
            onInput = onInput,
            onPaste = null,
            onGo = onSave,
            label = stringResource(R.string.reader_tab_edit_address_label),
            hint = if (clears) stringResource(R.string.reader_tab_edit_clears) else null,
            focused = false,
            modifier = Modifier.padding(horizontal = Tokens.Reader.sheetPadding),
        )
    }
}

@Composable
internal fun RemoveTabDialog(tab: WebTabUi, tabs: TabsController, onDismiss: () -> Unit) {
    val note by produceState<SiteDataNote?>(initialValue = null, tab.id) { value = tabs.removalNote(tab.id) }
    RemoveTabContent(
        name = tab.label,
        note = note,
        onRemove = {
            onDismiss()
            tabs.remove(tab.id)
        },
        onDismiss = onDismiss,
    )
}

// The confirmation waits for what happens to the data, so it never says the wrong thing.
@Composable
internal fun RemoveTabContent(name: String, note: SiteDataNote?, onRemove: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.reader_remove_title, name)) },
        text = {
            note?.let {
                Text(
                    stringResource(
                        when (it) {
                            SiteDataNote.CLEARS -> R.string.reader_tab_remove_clears
                            SiteDataNote.SHARED -> R.string.reader_tab_remove_shared
                            SiteDataNote.KEPT -> R.string.reader_tab_remove_kept
                        },
                    ),
                )
            }
        },
        confirmButton = {
            DialogButton(R.string.reader_remove, onRemove, enabled = note != null, destructive = true)
        },
        dismissButton = { DialogButton(R.string.reader_cancel, onDismiss) },
    )
}

@Composable
internal fun ClearSiteDataDialog(onClear: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.reader_clear_site_data_title)) },
        text = { Text(stringResource(R.string.reader_clear_site_data_body)) },
        confirmButton = {
            DialogButton(
                R.string.reader_clear,
                {
                    onDismiss()
                    onClear()
                },
                destructive = true,
            )
        },
        dismissButton = { DialogButton(R.string.reader_cancel, onDismiss) },
    )
}

