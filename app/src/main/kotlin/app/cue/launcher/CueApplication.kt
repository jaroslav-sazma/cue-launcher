package app.cue.launcher

import android.app.Application
import app.cue.launcher.di.AppGraph
import app.cue.launcher.system.safe.discardSafeCopies
import dev.zacsweers.metro.createGraphFactory

class CueApplication : Application() {

    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        // The reader's process must not touch the launcher: discarding the vault's copies there would
        // pull them from under the unlocked vault, and the graph opens cue.db and settings.json, which
        // assume a single process. Nothing in that process may reach graph.
        if (isReaderProcess(getProcessName(), packageName)) return
        discardSafeCopies(this)
        graph = createGraphFactory<AppGraph.Factory>().create(this)
    }
}

internal fun isReaderProcess(processName: String, packageName: String): Boolean =
    processName == "$packageName$READER_PROCESS_SUFFIX"

internal const val READER_PROCESS_SUFFIX = ":reader"
