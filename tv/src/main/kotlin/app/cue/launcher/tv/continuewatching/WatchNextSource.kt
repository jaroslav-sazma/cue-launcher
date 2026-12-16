package app.cue.launcher.tv.continuewatching

import android.app.Application
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.media.tv.TvContract
import android.util.Log
import app.cue.launcher.tv.apps.AppLabels
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

// The observer lives exactly as long as the flow is collected, which the home screen does through
// collectAsStateWithLifecycle: registered on start, read afresh then, unregistered on stop. Whatever
// changed while the screen was stopped is caught up by that first read.
@Inject
class WatchNextSource(private val context: Application) : ContinueWatchingSource {

    private val resolver = context.contentResolver
    private val packageManager = context.packageManager
    private val labels = AppLabels<LabelKey>()

    // Selection stays null: without the signature permission ACCESS_ALL_EPG_DATA the provider throws
    // a SecurityException on any selection, so rows are filtered in code (03-IMPLEMENTACE.md §3.1).
    private val reader = WatchNextReader(
        query = { projection ->
            resolver.query(TvContract.WatchNextPrograms.CONTENT_URI, projection, null, null, null)
        },
        onColumnFailure = { failure -> Log.w(TAG, "Watch Next rejected a projection: ${failure.message}") },
    )

    // A failed read keeps the observer and the last good list: a vendor provider may throw anything
    // once (an IllegalStateException as well as a busy database), and the next change reads again.
    override fun state(): Flow<ContinueState> = flow {
        if (!hasPermission()) {
            emit(ContinueState.NeedsPermission)
            return@flow
        }
        var last: ContinueState = NOT_READ
        emitAll(changes().map { read(fallback = last).also { last = it } })
    }
        .catch { failure ->
            if (failure is CancellationException || failure !is Exception) throw failure
            Log.w(TAG, "Watch Next could not be observed (${failure.javaClass.simpleName})")
            emit(if (failure is SecurityException) ContinueState.NeedsPermission else NOT_READ)
        }
        .flowOn(Dispatchers.IO)

    private fun hasPermission(): Boolean =
        context.checkSelfPermission(READ_TV_LISTINGS) == PackageManager.PERMISSION_GRANTED

    private fun changes(): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        resolver.registerContentObserver(TvContract.WatchNextPrograms.CONTENT_URI, true, observer)
        trySend(Unit)
        awaitClose { resolver.unregisterContentObserver(observer) }
    }.buffer(Channel.CONFLATED)

    @Suppress("TooGenericExceptionCaught")
    private fun read(fallback: ContinueState): ContinueState = try {
        val items = labels.read(context.resources.configuration.locales) { label ->
            continueItemsOf(reader.read()) { packageName -> labelOf(packageName, label) }
        }
        ContinueState.Items(items, read = setOf(ContinueOrigin.WatchNext))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: SecurityException) {
        ContinueState.NeedsPermission
    } catch (failure: Exception) {
        Log.w(TAG, "Watch Next could not be read (${failure.javaClass.simpleName})")
        fallback
    }

    private fun labelOf(packageName: String, label: (LabelKey, () -> String) -> String): String? = try {
        val info = packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
        info.applicationInfo?.let { app ->
            label(LabelKey(packageName, info.lastUpdateTime)) { packageManager.getApplicationLabel(app).toString() }
        }
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    private data class LabelKey(val packageName: String, val updatedAt: Long)

    private companion object {
        const val TAG = "CueTvWatchNext"

        // Nothing read yet, which must prune none of its hidden titles.
        val NOT_READ = ContinueState.Items(emptyList(), read = emptySet())
    }
}

// The SDK publishes no constant for it; androidx.tvprovider would, for this one string.
const val READ_TV_LISTINGS = "android.permission.READ_TV_LISTINGS"
