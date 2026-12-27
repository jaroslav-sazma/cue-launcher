package app.cue.launcher.feature.reader

import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cue.launcher.R
import app.cue.launcher.data.reader.db.FeedEntity
import app.cue.launcher.data.reader.load.ReaderClock
import app.cue.launcher.designsystem.FlashState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch

@Composable
internal fun SourcesPage(
    graph: ReaderGraph,
    flash: FlashState,
    opml: OpmlHost,
    onBack: () -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val page by remember(graph) { sourcesPageOf(graph) }.collectAsStateWithLifecycle(initialValue = null)
    val feeds = page?.feeds
    val rows = page?.rows
    ReportDrawnWhen { rows != null }
    var renaming by rememberSaveable { mutableStateOf<Long?>(null) }
    var removing by rememberSaveable { mutableStateOf<Long?>(null) }
    val scope = rememberCoroutineScope()
    val actions = remember(graph, flash, opml, onBack, onAdd) {
        SourcesActions(
            onBack = onBack,
            onAdd = onAdd,
            onImport = opml::import,
            onExport = opml::export,
            onRename = { renaming = it.feedId },
            onRemove = { removing = it.feedId },
            onMove = { id, to -> flash.write { graph.repository.move(id, to) } != null },
        )
    }
    SourcesScreen(rows = rows, actions = actions, flash = flash, modifier = modifier)
    feeds?.firstOrNull { it.id == renaming }?.let { feed ->
        RenameDialog(
            feed = feed,
            onDismiss = { renaming = null },
            onRename = { name ->
                renaming = null
                scope.launch { flash.write { graph.repository.rename(feed.id, name) } }
            },
        )
    }
    feeds?.firstOrNull { it.id == removing }?.let { feed ->
        RemoveDialog(
            name = SourceLabel.of(feed).name,
            onDismiss = { removing = null },
            onRemove = {
                removing = null
                scope.launch { flash.write { graph.repository.remove(feed.id) } }
            },
        )
    }
}

private class SourcesPageUi(val feeds: List<FeedEntity>, val rows: List<SourceRowUi>)

private fun sourcesPageOf(graph: ReaderGraph): Flow<SourcesPageUi> {
    val clock = graph.clock
    val feeds = graph.repository.feeds.batchedWhile(graph.loader.state, { it.running }, ArticleListModel.BATCH_MILLIS)
    return combine(feeds, minuteTicks(clock)) { list, now ->
        val zone = clock.zone()
        SourcesPageUi(list, list.map { SourceRowUi(it.id, SourceLabel.of(it), it.url, SourceStatus.of(it, now, zone)) })
    }.flowOn(Dispatchers.Default)
}

// Collected only while the page is started, so the ages it keeps fresh tick for no one else.
fun minuteTicks(clock: ReaderClock): Flow<Long> = flow {
    while (true) {
        val now = clock.now()
        emit(now)
        delay(MINUTE_MILLIS - now % MINUTE_MILLIS)
    }
}

private const val MINUTE_MILLIS = 60_000L

// An empty field gives the source back the feed's own name.
@Composable
internal fun RenameDialog(feed: FeedEntity, onDismiss: () -> Unit, onRename: (String?) -> Unit) {
    var name by rememberSaveable(feed.id) { mutableStateOf(feed.name.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.reader_rename)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text(stringResource(R.string.reader_rename_label)) },
                placeholder = { Text(feed.title ?: SourceLabel.of(feed).host) },
                supportingText = { Text(stringResource(R.string.reader_rename_hint)) },
            )
        },
        confirmButton = { DialogButton(R.string.reader_save, { onRename(name.trim().ifEmpty { null }) }) },
        dismissButton = { DialogButton(R.string.reader_cancel, onDismiss) },
    )
}

@Composable
internal fun RemoveDialog(name: String, onDismiss: () -> Unit, onRemove: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.reader_remove_title, name)) },
        text = { Text(stringResource(R.string.reader_remove_body)) },
        confirmButton = { DialogButton(R.string.reader_remove, onRemove, destructive = true) },
        dismissButton = { DialogButton(R.string.reader_cancel, onDismiss) },
    )
}
