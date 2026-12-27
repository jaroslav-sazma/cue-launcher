package app.cue.launcher.feature.reader

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cue.launcher.R
import app.cue.launcher.data.reader.html.FeedLink
import app.cue.launcher.data.reader.icons.IconOwner
import app.cue.launcher.data.reader.load.ReaderRules
import app.cue.launcher.data.reader.sources.SourceProbe
import app.cue.launcher.data.reader.tabs.TabAdd
import app.cue.launcher.data.reader.tabs.TabRules
import app.cue.launcher.designsystem.Flash
import app.cue.launcher.designsystem.FlashState
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.ModalSheet
import app.cue.launcher.designsystem.SheetConfirmButton
import app.cue.launcher.designsystem.SheetFrame
import app.cue.launcher.designsystem.SheetHeader
import app.cue.launcher.designsystem.SheetSecondaryButton
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.designsystem.rememberExpandedSheetState
import app.cue.launcher.designsystem.rememberSheetExit
import kotlinx.coroutines.launch

// The look needs the network, so it runs in the screen's scope; adding only writes, and runs to its end.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddSourceSheet(
    graph: ReaderGraph,
    flash: FlashState,
    onAddTab: suspend (String) -> TabAdd?,
    tabs: List<WebTabUi>,
    onDismiss: () -> Unit,
) {
    val flow = remember(graph) {
        AddSourceFlow(
            probe = graph.sources::probe,
            add = { feed -> graph.sources.add(feed).also { graph.loader.showAdded() } },
        )
    }
    val step by flow.step.collectAsStateWithLifecycle()
    val sources by graph.sourceItems.items.collectAsStateWithLifecycle()
    val stored = LocalSiteIcons.current.stamps.keys
    val iconOf = remember(sources, tabs, stored) {
        { site: SheetSite -> SheetIcons.ownerOf(site, sources.orEmpty(), tabs, stored) }
    }
    var input by rememberSaveable { mutableStateOf("") }
    val sheet = rememberExpandedSheetState()
    val exit = rememberSheetExit(sheet, onDismiss)
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(step) {
        val added = step as? AddStep.Added ?: return@LaunchedEffect
        flash.show(Flash(resources.getString(R.string.reader_source_added, added.title)))
        exit {}
    }
    val actions = remember(flow, graph) {
        object : AddSourceActions {
            override fun onInput(text: String) {
                input = text
            }

            override fun onPaste() {
                clipboardText(context)?.let { input = it }
            }

            override fun onSubmit() {
                graph.session.onScreen { flow.submit(input) }
            }

            override fun onChoose(link: FeedLink) {
                graph.session.onScreen { flow.choose(link) }
            }

            override fun onConfirm() {
                scope.launch { flash.write { flow.confirm() } }
            }

            override fun onBack() = flow.back()

            override fun onClose() = exit {}

            // A full bar is told over the sheet; the page's address passed the rule already.
            override fun onAddAsTab() {
                val page = (flow.step.value as? AddStep.NoFeed)?.page ?: return
                scope.launch {
                    when (onAddTab(page.url)) {
                        is TabAdd.Added, is TabAdd.Known -> exit {}
                        TabAdd.Full -> flash.show(
                            Flash(
                                resources.getQuantityString(
                                    R.plurals.reader_tabs_full,
                                    TabRules.MAX_TABS,
                                    TabRules.MAX_TABS,
                                ),
                            ),
                        )
                        is TabAdd.Invalid, null -> Unit
                    }
                }
            }
        }
    }
    ModalSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        AddSourceContent(step = step, input = input, actions = actions, iconOf = iconOf)
    }
}

internal fun clipboardText(context: Context): String? = context.getSystemService(ClipboardManager::class.java)
    ?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
    ?.takeIf { it.isNotEmpty() }

@Composable
internal fun AddSourceContent(
    step: AddStep,
    input: String,
    actions: AddSourceActions,
    modifier: Modifier = Modifier,
    iconOf: (SheetSite) -> IconOwner? = { null },
) {
    val backable = step is AddStep.Preview || step is AddStep.Choose || step is AddStep.NoFeed
    val site = SheetIcons.siteOf(step)?.let { SiteMark(iconOf(it), SourceLabel(it.host, it.host).monogram) }
    SheetFrame(
        modifier = modifier,
        gap = Tokens.Reader.sheetGap,
        header = {
            SheetHeader(
                title = stringResource(R.string.reader_add_source),
                onClose = actions::onClose,
                onBack = if (backable) actions::onBack else null,
                backDescription = R.string.reader_back,
            )
        },
        footer = if (step is AddStep.Choose || step is AddStep.Added) {
            null
        } else {
            { AddSourceFooter(step, input, actions) }
        },
    ) {
        when (step) {
            is AddStep.Edit -> AddressField(input, step.notice, enabled = true, actions = actions)
            is AddStep.Looking -> AddressField(input, null, enabled = false, actions = actions)
            is AddStep.Preview -> FeedPreview(step.feed, site)
            is AddStep.Adding -> FeedPreview(step.preview.feed, site)
            is AddStep.Choose -> FeedChoices(step, site, actions::onChoose)
            is AddStep.NoFeed -> SiteHeading(
                site = site,
                title = stringResource(R.string.reader_no_feed),
                address = SourceAddress.shown(step.page.url),
                style = MaterialTheme.typography.titleMediumEmphasized,
            )
            is AddStep.Added -> Unit
        }
    }
}

@Composable
private fun AddSourceFooter(step: AddStep, input: String, actions: AddSourceActions) {
    when (step) {
        is AddStep.Edit -> SheetConfirmButton(
            label = stringResource(R.string.reader_continue),
            onClick = if (AddSourceFlow.canSubmit(input)) actions::onSubmit else null,
        )
        is AddStep.Looking, is AddStep.Adding -> Working()
        is AddStep.Preview -> SheetConfirmButton(stringResource(R.string.reader_add), actions::onConfirm)
        is AddStep.NoFeed -> {
            SheetConfirmButton(stringResource(R.string.reader_add_as_tab), actions::onAddAsTab)
            SheetSecondaryButton(stringResource(R.string.reader_other_address), actions::onBack)
        }
        is AddStep.Choose, is AddStep.Added -> Unit
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Working() {
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        LoadingIndicator(modifier = Modifier.size(Tokens.Reader.loadingIndicator))
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AddressField(input: String, notice: AddNotice?, enabled: Boolean, actions: AddSourceActions) {
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(Unit) { focus.requestFocus() }
    OutlinedTextField(
        value = input,
        onValueChange = actions::onInput,
        enabled = enabled,
        singleLine = true,
        label = { Text(stringResource(R.string.reader_address_label)) },
        isError = notice != null,
        supportingText = { Text(notice?.let { noticeText(it) } ?: stringResource(R.string.reader_address_hint)) },
        trailingIcon = {
            IconButton(onClick = actions::onPaste, enabled = enabled, shapes = IconButtonDefaults.shapes()) {
                GlyphIcon(
                    name = GLYPH_PASTE,
                    size = Tokens.Reader.glyph,
                    tint = LocalContentColor.current,
                    contentDescription = stringResource(R.string.reader_paste),
                )
            }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(
            onGo = {
                if (AddSourceFlow.canSubmit(input)) {
                    focusManager.clearFocus()
                    actions.onSubmit()
                }
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Tokens.Reader.sheetPadding)
            .focusRequester(focus),
    )
}

@Composable
private fun noticeText(notice: AddNotice): String = when (notice) {
    is AddNotice.Problem -> addressProblemText(notice.problem)
    is AddNotice.Error -> fetchErrorText(notice.error, notice.code)
    AddNotice.Known -> stringResource(R.string.reader_source_known)
    AddNotice.Full ->
        pluralStringResource(R.plurals.reader_sources_full, ReaderRules.MAX_SOURCES, ReaderRules.MAX_SOURCES)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FeedPreview(feed: SourceProbe.Feed, site: SiteMark?) {
    val scheme = MaterialTheme.colorScheme
    SiteHeading(
        site = site,
        title = feed.title,
        address = SourceAddress.shown(feed.url),
        style = MaterialTheme.typography.titleLargeEmphasized,
    )
    Text(
        text = stringResource(R.string.reader_latest),
        style = MaterialTheme.typography.labelLargeEmphasized,
        color = scheme.primary,
        modifier = Modifier.padding(horizontal = Tokens.Reader.sheetPadding),
    )
    if (feed.latestTitles.isEmpty()) {
        Text(
            text = stringResource(R.string.reader_latest_none),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = Tokens.Reader.sheetPadding),
        )
    } else {
        SheetRows(feed.latestTitles) { index, title ->
            SegmentedListItem(
                shapes = ListItemDefaults.segmentedShapes(index = index, count = feed.latestTitles.size),
                colors = ListItemDefaults.segmentedColors(containerColor = scheme.surfaceContainer),
            ) {
                Text(text = title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FeedChoices(step: AddStep.Choose, site: SiteMark?, onChoose: (FeedLink) -> Unit) {
    val feeds = step.page.feeds
    val scheme = MaterialTheme.colorScheme
    SiteHeading(
        site = site,
        title = pluralStringResource(R.plurals.reader_page_feeds, feeds.size, feeds.size),
        address = SourceAddress.shown(step.page.url),
        style = MaterialTheme.typography.titleMediumEmphasized,
    )
    step.notice?.let {
        Text(
            text = noticeText(it),
            color = scheme.error,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = Tokens.Reader.sheetPadding),
        )
    }
    SheetRows(feeds) { index, link ->
        SegmentedListItem(
            onClick = { onChoose(link) },
            shapes = ListItemDefaults.segmentedShapes(index = index, count = feeds.size),
            colors = ListItemDefaults.segmentedColors(containerColor = scheme.surfaceContainer),
            supportingContent = {
                Text(SourceAddress.shown(link.url), maxLines = 1, overflow = TextOverflow.Ellipsis)
            },
            trailingContent = {
                GlyphIcon(
                    name = GLYPH_CHEVRON_RIGHT,
                    size = Tokens.Reader.glyph,
                    tint = LocalContentColor.current,
                    modifier = Modifier.clearAndSetSemantics {},
                )
            },
        ) {
            Text(link.title ?: SourceAddress.shown(link.url), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

internal const val GLYPH_PASTE = "content-paste"

private const val GLYPH_CHEVRON_RIGHT = "chevron-right"
