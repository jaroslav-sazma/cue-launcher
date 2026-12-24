package app.cue.launcher.data.reader.opml

import app.cue.launcher.data.reader.db.ReaderLoadDao
import app.cue.launcher.data.reader.load.LoadKind
import app.cue.launcher.data.reader.load.NewSource
import app.cue.launcher.data.reader.load.ReaderClock
import app.cue.launcher.data.reader.load.ReaderLoader
import app.cue.launcher.data.reader.load.ReaderStore
import java.io.InputStream
import java.io.OutputStream

sealed interface OpmlPreview {

    data class Ready(val summary: OpmlSummary) : OpmlPreview

    data object NoSources : OpmlPreview

    data object NotOpml : OpmlPreview

    data object TooLarge : OpmlPreview
}

// The import's load sweeps nothing away.
class OpmlTransfer(
    private val reader: OpmlReader,
    private val writer: OpmlWriter,
    private val dao: ReaderLoadDao,
    private val store: ReaderStore,
    private val loader: ReaderLoader,
    private val clock: ReaderClock,
) {

    suspend fun preview(input: InputStream): OpmlPreview = when (val read = reader.read(input)) {
        OpmlRead.NotOpml -> OpmlPreview.NotOpml
        OpmlRead.TooLarge -> OpmlPreview.TooLarge
        is OpmlRead.Sources -> {
            val summary = OpmlReader.summarize(read, dao.feeds().map { it.url }.toSet())
            if (summary.isEmpty) OpmlPreview.NoSources else OpmlPreview.Ready(summary)
        }
    }

    suspend fun import(summary: OpmlSummary): Int {
        val added = store.addAll(summary.toAdd.map { NewSource(it.url, it.title, it.siteUrl) }, clock.now())
        if (added.isNotEmpty()) loader.load(LoadKind.IMPORT)
        return added.size
    }

    // Each source under the name the reader shows, a renamed one under its own.
    // In the order of the Sources screen, the order they were added in.
    suspend fun export(output: OutputStream, title: String): Int {
        val sources = dao.feeds().map { OpmlSource(it.url, it.name ?: it.title, it.siteUrl) }
        writer.write(output, sources, title, clock.now())
        return sources.size
    }
}
