package app.cue.launcher.watch.datalayer

import android.app.Application
import android.content.Context
import android.util.AtomicFile
import android.util.Log
import app.cue.launcher.watch.widget.CueWidget
import app.cue.launcher.watch.widget.WidgetRedraws
import app.cue.launcher.wearcontract.WatchContent
import app.cue.launcher.wearcontract.WatchContentRead
import app.cue.launcher.wearcontract.WearCodec
import app.cue.launcher.wearcontract.readWatchContent
import app.cue.launcher.wearcontract.replacesStoredContent
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

// The content the phone last sent, kept as it came so the widget and the app draw from it without
// the phone. Written whole through AtomicFile, so a process killed halfway leaves the previous one.
// A content of another protocol is never stored: it only tells the widget which side to update.
@SingleIn(AppScope::class)
@Inject
class WatchContentStore(application: Application, private val peerStatus: PeerStatusStore) {

    private val file = AtomicFile(File(application.filesDir, FILE))
    private val stored = MutableStateFlow(0)

    // True when it replaced what was stored, or told something new about the phone's app; a newer
    // content already stored is kept.
    suspend fun store(bytes: ByteArray): Boolean = withContext(Dispatchers.IO) {
        val read = readWatchContent(bytes)
        if (read !is WatchContentRead.Current) {
            Log.i(TAG, "Content not stored: $read")
            return@withContext read is WatchContentRead.Mismatch && peerStatus.record(peerStatusOf(read.compatibility))
        }
        val learnt = peerStatus.record(PeerStatus.READY)
        val replaced = synchronized(file) {
            val storedAt = readStored()?.generatedAt
            if (!replacesStoredContent(storedAt, read.content.generatedAt, System.currentTimeMillis())) {
                return@synchronized false
            }
            write(WearCodec.encode(WatchContent.serializer(), read.content))
            Log.i(TAG, "Content stored: ${read.content.entries.size} entries, made at ${read.content.generatedAt}")
            true
        }
        if (replaced) stored.update { it + 1 }
        replaced || learnt
    }

    // The phone deleted its content: the watch was removed there. True when something was stored.
    suspend fun clear(): Boolean = withContext(Dispatchers.IO) {
        val cleared = synchronized(file) {
            val had = file.baseFile.exists()
            file.delete()
            had
        }
        if (cleared) {
            Log.i(TAG, "Content cleared: the phone deleted it")
            stored.update { it + 1 }
        }
        cleared
    }

    suspend fun content(): WatchContent? = withContext(Dispatchers.IO) { synchronized(file) { readStored() } }

    // The stored content now and after every store, for a screen that follows it while started.
    fun contents(): Flow<WatchContent?> = stored.map { content() }

    private fun readStored(): WatchContent? {
        val bytes = try {
            file.readFully()
        } catch (_: IOException) {
            return null
        }
        return (readWatchContent(bytes) as? WatchContentRead.Current)?.content
    }

    private fun write(bytes: ByteArray) {
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (failure: IOException) {
            file.failWrite(stream)
            Log.w(TAG, "Content not stored", failure)
        }
    }

    private companion object {
        const val FILE = "watch_content.json"
        const val TAG = "CueWatch"
    }
}

// Whatever Glance throws stays here: a widget that cannot draw must not take the service storing
// the content, or the app's screen, down with it. While the app's launch animation runs it waits (WidgetRedraws).
@Suppress("TooGenericExceptionCaught")
internal suspend fun redrawWidget(context: Context) {
    if (!WidgetRedraws.admit(context)) return
    try {
        CueWidget().triggerUpdateAll(context)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        Log.w("CueWatch", "The widget could not be redrawn", failure)
    }
}
