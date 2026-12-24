package app.cue.launcher.system.reader

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import app.cue.launcher.data.reader.ReaderConfig
import app.cue.launcher.data.reader.ReaderFiles
import app.cue.launcher.data.reader.SiteData
import app.cue.launcher.data.reader.backup.ReaderReplaced
import app.cue.launcher.data.reader.backup.ReaderTransfer
import app.cue.launcher.feature.reader.ReaderGraph
import app.cue.launcher.feature.reader.ReaderGraphs
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

// The one bridge from the launcher's process into the reader's: unexported, so only this app's uid
// reaches it. It is created as the reader's process starts, before Application.onCreate, so it opens
// nothing until a call asks for it.
@Suppress("TooManyFunctions")
class ReaderConfigProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? = ReaderProcessExit.call {
        when (method) {
            ReaderBridge.DISABLE -> {
                disable()
                Bundle.EMPTY
            }
            ReaderBridge.EXPORT -> export()
            ReaderBridge.REPLACE -> replace(arg)
            else -> null
        }
    }

    private fun export(): Bundle? {
        val context = context ?: return null
        val config = runBlocking { ReaderGraphs.of(context).backup.export() }
        return result(ReaderTransfer.write(ReaderFiles.transfer(context), config))
    }

    // Written through this process's own Room, so an open reader redraws by itself.
    private fun replace(name: String?): Bundle? {
        val context = context ?: return null
        return ReaderTransfer.take(ReaderFiles.transfer(context), name)?.let { replace(context, it) }
    }

    private fun replace(context: Context, config: ReaderConfig): Bundle {
        val graph = ReaderGraphs.of(context)
        val replaced = runBlocking { graph.backup.replace(config) }
        afterReplace(context, graph, replaced)
        return result(ReaderBridge.DONE)
    }

    // The answer does not wait for this: the first touch of Chromium in a cold process alone may take
    // longer than the launcher waits. The process's exit waits for it instead. A dropped tab's view
    // goes before its website's data, as Remove has it, so no page of it is left to write any.
    private fun afterReplace(context: Context, graph: ReaderGraph, replaced: ReaderReplaced) {
        if (replaced.removedImages.isNotEmpty()) {
            val release = ReaderProcessExit.hold()
            thread(name = "CueReaderEviction") {
                try {
                    graph.images.evict(replaced.removedImages)
                } finally {
                    release()
                }
            }
        }
        if (replaced.droppedTabs.isEmpty()) return
        val sites = SiteData.clearedByRestore(
            replaced.droppedTabs.map { it.url },
            replaced.tabs.map { it.url },
            graph.http::registrableDomain,
        )
        val dropped = replaced.droppedTabs.mapTo(HashSet()) { it.id }
        val release = ReaderProcessExit.hold()
        Handler(Looper.getMainLooper()).post {
            var handedOn = false
            try {
                ReaderWebViews.destroyTabs(dropped)
                val left = AtomicInteger(sites.size)
                sites.forEach { site ->
                    ReaderWebViews.clearSite(context, site) { if (left.decrementAndGet() == 0) release() }
                }
                if (sites.isEmpty()) release()
                handedOn = true
            } finally {
                if (!handedOn) release()
            }
        }
    }

    private fun result(value: String): Bundle = Bundle().apply { putString(ReaderBridge.RESULT, value) }

    private fun onMain(block: () -> Unit) {
        val done = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            try {
                block()
            } finally {
                done.countDown()
            }
        }
        done.await(WEBVIEW_WAIT_SECONDS, TimeUnit.SECONDS)
    }

    // The images' cache, on disk and in memory; a process the call itself started has built no graph,
    // and none is built for it. Then the websites' HTTP cache, on the main thread as WebView wants it;
    // the logins and the sites' storage stay. The launcher waits 5 s for the whole call.
    private fun disable() {
        val context = context ?: return
        val graph = ReaderGraphs.peek()
        if (graph != null) graph.images.clear() else File(context.cacheDir, ReaderFiles.IMAGE_CACHE).deleteRecursively()
        if (!ReaderWebViews.hasData(context)) return
        onMain {
            ReaderWebViews.destroyAll()
            ReaderWebViews.clearHttpCache(context)
        }
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0
}

private const val WEBVIEW_WAIT_SECONDS = 4L

internal object ReaderBridge {

    const val DISABLE = "disable"

    const val EXPORT = "export"

    const val REPLACE = "replace"

    const val RESULT = "result"

    const val DONE = "done"

    fun authority(packageName: String): String = "$packageName.reader"
}
