package app.cue.launcher.feature.reader

import android.content.ContentResolver
import android.content.res.Resources
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.cue.launcher.R
import app.cue.launcher.data.reader.load.ReaderRules
import app.cue.launcher.data.reader.opml.OpmlPreview
import app.cue.launcher.data.reader.opml.OpmlSummary
import app.cue.launcher.data.reader.opml.OpmlTransfer
import app.cue.launcher.designsystem.Flash
import app.cue.launcher.designsystem.FlashState
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.system.reader.PlatformReaderLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

// The limit, when there is one, is the text's second number.
@Immutable
data class SummaryLine(@param:PluralsRes val text: Int, val count: Int, val limit: Int? = null)

object OpmlSummaryLines {

    fun of(summary: OpmlSummary): List<SummaryLine> = listOfNotNull(
        SummaryLine(R.plurals.reader_opml_adds, summary.toAdd.size),
        summary.alreadyPresent.takeIf { it > 0 }?.let { SummaryLine(R.plurals.reader_opml_present, it) },
        summary.unusable.takeIf { it > 0 }?.let { SummaryLine(R.plurals.reader_opml_unusable, it) },
        summary.overCap.takeIf { it > 0 }?.let {
            SummaryLine(R.plurals.reader_opml_over_cap, it, ReaderRules.MAX_SOURCES)
        },
    )
}

// No type filter in the picker: providers name OPML files every way, so the file's content decides.
@Stable
class OpmlHost(
    private val transfer: OpmlTransfer,
    private val flash: FlashState,
    private val scope: CoroutineScope,
    private val resolver: ContentResolver,
    private val resources: Resources,
    private val own: OwnLaunch?,
) {

    var summary by mutableStateOf<OpmlSummary?>(null)
        private set

    internal var opener: ActivityResultLauncher<Array<String>>? = null

    internal var creator: ActivityResultLauncher<String>? = null

    fun import() = pick { opener?.launch(arrayOf(ANY_TYPE)) }

    fun export() = pick { creator?.launch(resources.getString(R.string.reader_opml_file_name)) }

    fun onPicked(uri: Uri?) {
        if (uri == null) return
        scope.launch {
            val preview = withContext(Dispatchers.IO) {
                readable { resolver.openInputStream(uri)?.use { transfer.preview(it) } }
            }
            when (preview) {
                null -> flash.show(R.string.reader_opml_unreadable, error = true)
                OpmlPreview.NoSources -> flash.show(R.string.reader_opml_no_sources)
                OpmlPreview.NotOpml -> flash.show(R.string.reader_opml_not_opml, error = true)
                OpmlPreview.TooLarge -> flash.show(R.string.reader_opml_too_large, error = true)
                is OpmlPreview.Ready -> summary = preview.summary
            }
        }
    }

    fun onCreated(uri: Uri?) {
        if (uri == null) return
        scope.launch {
            val title = resources.getString(R.string.reader_opml_title)
            val count = withContext(Dispatchers.IO) {
                readable { resolver.openOutputStream(uri, "wt")?.use { transfer.export(it, title) } }
            }
            if (count == null) {
                flash.show(R.string.reader_opml_unwritable, error = true)
            } else {
                flash.show(Flash(resources.getQuantityString(R.plurals.reader_opml_exported, count, count)))
            }
        }
    }

    fun confirm() {
        val chosen = summary ?: return
        summary = null
        scope.launch {
            val added = flash.write { transfer.import(chosen) } ?: return@launch
            flash.show(Flash(resources.getQuantityString(R.plurals.reader_opml_imported, added, added)))
        }
    }

    fun dismiss() {
        summary = null
    }

    private fun pick(launch: () -> Unit) {
        if (own?.launch(launch) == false) flash.show(R.string.reader_opml_no_picker, error = true)
    }

    // Trap: a provider's stream and the parser beneath it can throw anything, as with a feed.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun <T> readable(block: suspend () -> T?): T? = try {
        block()
    } catch (_: IOException) {
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: RuntimeException) {
        PlatformReaderLog.warn("An OPML file failed", e)
        null
    }

    private companion object {
        const val ANY_TYPE = "*/*"
    }
}

@Composable
internal fun rememberOpmlHost(transfer: OpmlTransfer, flash: FlashState, own: OwnLaunch?): OpmlHost {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val resources = LocalResources.current
    val host = remember(transfer, flash, scope, resources, own) {
        OpmlHost(transfer, flash, scope, context.contentResolver, resources, own)
    }
    val opener = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), host::onPicked)
    val creator = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(OPML_TYPE), host::onCreated)
    SideEffect {
        host.opener = opener
        host.creator = creator
    }
    return host
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun OpmlSummaryDialog(summary: OpmlSummary, onImport: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.reader_import_opml)) },
        text = { OpmlSummaryText(summary) },
        confirmButton = { DialogButton(R.string.reader_import, onImport, enabled = summary.toAdd.isNotEmpty()) },
        dismissButton = { DialogButton(R.string.reader_cancel, onDismiss) },
    )
}

@Composable
internal fun OpmlSummaryText(summary: OpmlSummary) {
    Column(verticalArrangement = Arrangement.spacedBy(Tokens.Reader.previewGap)) {
        OpmlSummaryLines.of(summary).forEach { line ->
            val limit = line.limit
            Text(
                if (limit == null) {
                    pluralStringResource(line.text, line.count, line.count)
                } else {
                    pluralStringResource(line.text, line.count, line.count, limit)
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DialogButton(
    @StringRes label: Int,
    onClick: () -> Unit,
    enabled: Boolean = true,
    destructive: Boolean = false,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        shapes = ButtonDefaults.shapes(),
        colors = if (destructive) {
            ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
        } else {
            ButtonDefaults.textButtonColors()
        },
    ) { Text(stringResource(label)) }
}

// The type the export asks the picker for: with it the provider keeps the name's .opml.
private const val OPML_TYPE = "text/x-opml"
