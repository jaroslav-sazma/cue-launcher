package app.cue.launcher.watch.datalayer

import android.app.Application
import android.content.Context
import android.util.AtomicFile
import android.util.Log
import app.cue.launcher.watch.stack.layoutsAt
import app.cue.launcher.watch.stack.outlineOf
import app.cue.launcher.watch.stack.showsTheSame
import app.cue.launcher.watch.widget.CueWidget
import app.cue.launcher.watch.widget.WidgetRedraws
import app.cue.launcher.watch.widget.widgetBehindAt
import app.cue.launcher.wearcontract.WatchContent
import app.cue.launcher.wearcontract.WatchContentRead
import app.cue.launcher.wearcontract.WatchLayout
import app.cue.launcher.wearcontract.keepsStoredHorizon
import app.cue.launcher.wearcontract.readWatchContent
import app.cue.launcher.wearcontract.replacesStoredContent
import app.cue.launcher.wearcontract.shownHash
import app.cue.launcher.wearcontract.widgetSignature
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
// A content of another protocol is never stored: it only tells the widget which side to update. The
// process keeps what it read or stored decoded (memory), so the widget's renders, the app's list
// and its taps parse the file once per process at most.
@Suppress("TooManyFunctions")
@SingleIn(AppScope::class)
@Inject
class WatchContentStore(private val application: Application, private val peerStatus: PeerStatusStore) {

    private val file = AtomicFile(File(application.filesDir, FILE))
    private val shapeFile = File(application.filesDir, SHAPE_FILE)
    private val stored = MutableStateFlow(0)

    @Volatile
    private var memory: Memory? = null

    // True when the widget has to draw anew: what it draws of the stored content changed
    // (widgetSignature), the content told something new about the phone's app, or, whatever came, the
    // widget's document falls behind the content held (widgetBehind). A newer content already stored
    // is kept, and so is one that shows the same (showsTheSame), which the phone sends whenever it is
    // asked: the app's list stays as it is. A content the file could not take is not kept either.
    suspend fun store(bytes: ByteArray): Boolean = withContext(Dispatchers.IO) {
        val read = readWatchContent(bytes)
        if (read !is WatchContentRead.Current) {
            Log.i(TAG, "Content not stored: $read")
            return@withContext read is WatchContentRead.Mismatch && peerStatus.record(peerStatusOf(read.compatibility))
        }
        val learnt = peerStatus.record(PeerStatus.READY)
        val now = System.currentTimeMillis()
        val (outcome, held) = synchronized(file) { replace(read.content, bytes, now) to memory?.content }
        if (outcome != Outcome.KEPT) stored.update { it + 1 }
        learnt || outcome == Outcome.WIDGET || widgetBehindAt(application, held, now)
    }

    // Under the file's lock. A kept content still writes the outline a content stored before the
    // outline was kept lacks (shapeNow).
    private fun replace(content: WatchContent, bytes: ByteArray, now: Long): Outcome {
        val current = remembered()
        val kept = when {
            !replacesStoredContent(current?.generatedAt, content.generatedAt, now) -> true
            current != null && showsTheSame(current, content, now) -> {
                Log.i(TAG, "Content unchanged, made at ${content.generatedAt}")
                true
            }
            else -> !write(bytes)
        }
        if (kept) {
            if (current != null && !shapeFile.exists()) writeShape(current)
            return Outcome.KEPT
        }
        memory = Memory(content)
        writeShape(content)
        Log.i(TAG, "Content stored: ${content.entries.size} entries, made at ${content.generatedAt}")
        val drawnAlike = current != null && current.widgetSignature(now) == content.widgetSignature(now)
        return if (drawnAlike) Outcome.CONTENT else Outcome.WIDGET
    }

    // For the content request: see heldShownHashOf.
    suspend fun heldShownHash(incoming: List<ByteArray>, now: Long): String? = withContext(Dispatchers.IO) {
        val contents = incoming.mapNotNull { (readWatchContent(it) as? WatchContentRead.Current)?.content }
        heldShownHashOf(content(), contents, now)
    }

    // The templates of the stack the stored content shows now, for the skeleton the app's first
    // frame draws: a few bytes read on the main thread, never the content, which waits for the
    // launch animation's end, unless the process holds it already. A content stored before the
    // outline was kept has none: the skeleton is the generic one, and the next store writes the
    // outline under the lock. No lock here: a store writing meanwhile costs the skeleton a card at
    // most, never the frame its wait.
    fun shapeNow(now: Long): List<WatchLayout> {
        memory?.let { held -> return held.content?.let { layoutsAt(outlineOf(it), now) }.orEmpty() }
        val outline = try {
            shapeFile.takeIf(File::exists)?.readText()
        } catch (_: IOException) {
            null
        }
        return outline?.let { layoutsAt(it, now) }.orEmpty()
    }

    // The phone deleted its content: the watch was removed there. True when something was stored.
    suspend fun clear(): Boolean = withContext(Dispatchers.IO) {
        val cleared = synchronized(file) {
            val had = file.baseFile.exists()
            file.delete()
            shapeFile.delete()
            memory = Memory(null)
            had
        }
        if (cleared) {
            Log.i(TAG, "Content cleared: the phone deleted it")
            stored.update { it + 1 }
        }
        cleared
    }

    suspend fun content(): WatchContent? {
        memory?.let { return it.content }
        return withContext(Dispatchers.IO) { contentNow() }
    }

    // On the calling thread: the file is read only when the process holds nothing yet.
    fun contentNow(): WatchContent? {
        memory?.let { return it.content }
        return synchronized(file) { remembered() }
    }

    // The stored content now and after every store, for a screen that follows it while started.
    fun contents(): Flow<WatchContent?> = stored.map { content() }

    // Under the file's lock.
    private fun remembered(): WatchContent? {
        memory?.let { return it.content }
        return readStored().also { memory = Memory(it) }
    }

    private fun readStored(): WatchContent? {
        val bytes = try {
            file.readFully()
        } catch (_: IOException) {
            return null
        }
        return (readWatchContent(bytes) as? WatchContentRead.Current)?.content
    }

    private fun writeShape(content: WatchContent): String = outlineOf(content).also { outline ->
        try {
            shapeFile.writeText(outline)
        } catch (failure: IOException) {
            Log.w(TAG, "Outline not stored: ${failure.javaClass.simpleName}")
        }
    }

    private fun write(bytes: ByteArray): Boolean {
        val stream = try {
            file.startWrite()
        } catch (failure: IOException) {
            Log.w(TAG, "Content not stored: ${failure.javaClass.simpleName}")
            return false
        }
        return try {
            stream.write(bytes)
            file.finishWrite(stream)
            true
        } catch (failure: IOException) {
            file.failWrite(stream)
            Log.w(TAG, "Content not stored: ${failure.javaClass.simpleName}")
            false
        }
    }

    // A null content is known to be absent.
    private class Memory(val content: WatchContent?)

    private enum class Outcome { KEPT, CONTENT, WIDGET }

    private companion object {
        const val FILE = "watch_content.json"
        const val SHAPE_FILE = "watch_stack_outline.txt"
        const val TAG = "CueWatch"
    }
}

// What the content request names: the content the store holds once the incoming ones are taken, as
// replace() takes them, while it would keep that one against one that shows the same; null
// otherwise, so the phone sends its content.
internal fun heldShownHashOf(stored: WatchContent?, incoming: List<WatchContent>, now: Long): String? {
    val held = incoming.fold(stored) { current, next ->
        val replaces = replacesStoredContent(current?.generatedAt, next.generatedAt, now) &&
            (current == null || !showsTheSame(current, next, now))
        if (replaces) next else current
    }
    return held?.takeIf { keepsStoredHorizon(it.horizonEnd, now) }?.shownHash()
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
        Log.w("CueWatch", "The widget could not be redrawn: ${failure.javaClass.simpleName}")
    }
}
