package app.cue.launcher.tv.continuewatching

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.database.SQLException
import android.util.Log
import app.cue.launcher.engine.WallClock
import app.cue.launcher.tv.helper.HelperProtocol
import app.cue.launcher.tv.settings.TvSettingsRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

// The YouTube history of this profile (design §5.3). Trap: one write at a time (review M5) — the
// provider's binder threads and the switch going off would otherwise interleave a record with the
// deletion meant to end them all; a record that finds the switch off is dropped.
@SingleIn(AppScope::class)
@Inject
class YoutubeHistory(
    private val database: ContinueDatabase,
    private val settings: TvSettingsRepository,
    private val clock: WallClock,
) {
    private val dao = database.youtube()

    private val writes = Dispatchers.IO.limitedParallelism(1)

    // What the helper found wrong with the target (design §4.7, M11); held by this process alone,
    // which the helper tells again with the next video or the next look at the sessions.
    private val mutableTrouble = MutableStateFlow(YoutubeTrouble.None)
    val trouble: StateFlow<YoutubeTrouble> = mutableTrouble.asStateFlow()

    fun observe(): Flow<List<YoutubeProgressEntity>> = dao.observe()

    private val leftovers = LeftoverCheck()

    suspend fun record(row: YoutubeProgressEntity): Boolean = withContext(writes) {
        if (!settings.youtubeResume.first()) return@withContext false
        leftovers.switchedOn()
        dao.record(row, clock.nowMillis())
        mutableTrouble.value = YoutubeTrouble.None
        true
    }

    suspend fun troubled(trouble: YoutubeTrouble) {
        if (settings.youtubeResume.first()) mutableTrouble.value = trouble
    }

    suspend fun prune() = withContext(writes) { dao.prune(clock.nowMillis()) }

    // Switched off: every row and every hidden YouTube title go, then VACUUM rebuilds the file and a
    // checkpoint empties its log, so that the titles do not linger in free pages — unless a reader
    // still holds the log, which is logged. Trap: it finishes even once its caller is cancelled; a
    // process that dies first leaves the rest to clearLeftovers.
    suspend fun clear() = withContext(NonCancellable + writes) {
        mutableTrouble.value = YoutubeTrouble.None
        dao.clear()
        database.openHelper.writableDatabase.run {
            execSQL("VACUUM")
            query("PRAGMA wal_checkpoint(TRUNCATE)").use { result ->
                if (!result.moveToFirst() || result.getInt(0) != 0) Log.w(TAG, "The log could not be emptied")
            }
        }
    }

    fun switchedOn() = leftovers.switchedOn()

    // Whatever a switch-off that did not finish left behind goes at the next read.
    suspend fun clearLeftovers() = leftovers.runIfDue {
        val left = withContext(writes) {
            if (settings.youtubeResume.first()) null else dao.anyLeft()
        } ?: return@runIfDue false
        if (left) clear()
        true
    }

    private companion object {
        const val TAG = "CueTvYoutube"
    }
}

// Rows and hidden YouTube titles are written only while the switch is on, so once a look with it off
// found nothing left, or deleted it, the next looks are skipped until the switch has been on again.
// A look that failed, found the switch on or overlapped a switch-on counts for nothing.
internal class LeftoverCheck {
    private val onAgain = AtomicLong()

    @Volatile
    private var lookedAt = -1L

    fun switchedOn() {
        onAgain.incrementAndGet()
    }

    suspend fun runIfDue(look: suspend () -> Boolean) {
        val at = onAgain.get()
        if (lookedAt == at) return
        if (look()) lookedAt = at
    }
}

enum class YoutubeTrouble {
    None,

    // The target's sessions show videos its log never names.
    Silent,

    // The profile's media sessions cannot be read on this TV.
    Unreadable,
}

// The YouTube videos left unfinished, read from the history while the screen collects; nothing while
// the switch is off. The rows are pruned whenever the screen starts reading them.
@Inject
class YoutubeContinueSource(
    private val application: Application,
    private val history: YoutubeHistory,
    private val settings: TvSettingsRepository,
) : ContinueWatchingSource {

    override fun state(): Flow<ContinueState> = youtubeStateOf(settings.youtubeResume, ::titles, ::clearLeftovers)
        .catch { failure ->
            if (failure is CancellationException || failure !is Exception) throw failure
            Log.w(TAG, "The YouTube history could not be read (${failure.javaClass.simpleName})")
            emit(YOUTUBE_NOT_READ)
        }
        .flowOn(Dispatchers.IO)

    private fun titles(): Flow<ContinueState> {
        history.switchedOn()
        val target = youtubeTargetOf(application)
        val label = labelOf(target)
        return history.observe()
            .onStart { pruneOnce() }
            .map { rows ->
                ContinueState.Items(rows.map { youtubeItemOf(it, target, label) }, read = setOf(ContinueOrigin.YouTube))
            }
    }

    private suspend fun clearLeftovers() {
        try {
            history.clearLeftovers()
        } catch (failure: SQLException) {
            Log.w(TAG, "The YouTube history could not be deleted (${failure.javaClass.simpleName})")
        }
    }

    private suspend fun pruneOnce() {
        try {
            history.prune()
        } catch (failure: SQLException) {
            Log.w(TAG, "The YouTube history could not be pruned (${failure.javaClass.simpleName})")
        }
    }

    private fun labelOf(packageName: String): String? = try {
        val packages = application.packageManager
        packages.getApplicationLabel(packages.getApplicationInfo(packageName, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    private companion object {
        const val TAG = "CueTvYoutube"
    }
}

// The titles while the switch is on; while it is off nothing is read, and what a switch-off that did
// not finish left behind is deleted first.
@OptIn(ExperimentalCoroutinesApi::class)
internal fun youtubeStateOf(
    on: Flow<Boolean>,
    titles: () -> Flow<ContinueState>,
    clearLeftovers: suspend () -> Unit,
): Flow<ContinueState> = on.flatMapLatest { switchedOn ->
    if (switchedOn) {
        titles()
    } else {
        flow {
            clearLeftovers()
            emit(YOUTUBE_NOT_READ)
        }
    }
}

private val YOUTUBE_NOT_READ = ContinueState.Items(emptyList(), read = emptySet())

// Watch Next and YouTube in one row, the last watched first.
@Inject
class CombinedContinueSource(
    private val watchNext: WatchNextSource,
    private val youtube: YoutubeContinueSource,
) : ContinueWatchingSource {
    override fun state(): Flow<ContinueState> = combine(watchNext.state(), youtube.state(), ::mergedContinueState)
}

// Each source keeps what it read (review D2): Watch Next still asking for its permission shows the
// YouTube titles with the request after them.
internal fun mergedContinueState(watchNext: ContinueState, youtube: ContinueState): ContinueState {
    val theirs = youtube as? ContinueState.Items
        ?: return if (youtube == ContinueState.Loading) ContinueState.Loading else watchNext
    return when (watchNext) {
        ContinueState.Loading -> ContinueState.Loading
        ContinueState.NeedsPermission -> if (theirs.items.isEmpty()) {
            ContinueState.NeedsPermission
        } else {
            ContinueState.Items(theirs.items, theirs.read, access = true)
        }
        is ContinueState.Items -> ContinueState.Items(
            (watchNext.items + theirs.items).sortedByDescending { it.lastEngagementMillis },
            watchNext.read + theirs.read,
            watchNext.access || theirs.access,
        )
    }
}

// The app followed in YouTube's place: YouTube, unless a debug build names another.
internal fun youtubeTargetOf(context: Context): String =
    youtubeTargetOverride(context)?.takeIf(PACKAGE_NAME::matches) ?: HelperProtocol.YOUTUBE_PACKAGE

private val PACKAGE_NAME = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
