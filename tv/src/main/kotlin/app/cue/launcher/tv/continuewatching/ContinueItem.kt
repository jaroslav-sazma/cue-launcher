package app.cue.launcher.tv.continuewatching

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.Flow

@Immutable
data class ContinueItem(
    val key: String,
    val packageName: String,
    val serviceLabel: String?,
    val title: String,
    val seasonNumber: String?,
    val episodeNumber: String?,
    val imageUri: String?,
    val intentUri: String?,
    val positionMillis: Long?,
    val durationMillis: Long?,
    val lastEngagementMillis: Long,
    val kind: ContinueKind = ContinueKind.Other,
    // A line under the title where the hero has room for it: a YouTube video's channel.
    val subtitle: String? = null,
) {
    // A row without a position (WATCH_NEXT_TYPE_NEXT, _NEW) shows no bar rather than an empty one.
    val progress: Float?
        get() = validDuration?.let { duration -> clampedPosition?.let { it.toFloat() / duration } }

    val remainingMillis: Long?
        get() = validDuration?.let { duration -> clampedPosition?.let { duration - it } }

    private val validDuration: Long?
        get() = durationMillis?.takeIf { it > 0 }

    private val clampedPosition: Long?
        get() = validDuration?.let { positionMillis?.coerceIn(0L, it) }
}

// What the row's "Series" and "Movies" filters sort by (01-UX-CHOVANI.md §5.3).
enum class ContinueKind { Movie, Series, Other }

// Where a title comes from; its key tells, so a hidden title's record does too.
enum class ContinueOrigin {
    WatchNext,
    YouTube,
    ;

    companion object {
        fun of(key: String): ContinueOrigin = if (key.startsWith(YOUTUBE_KEY_PREFIX)) YouTube else WatchNext
    }
}

sealed interface ContinueState {
    data object Loading : ContinueState

    data object NeedsPermission : ContinueState

    // read: the sources that were actually read, which alone may prune their hidden titles (review
    // D2) — a failed read of one looks like an empty one. access: Watch Next still needs its
    // permission, asked for after the titles other sources brought.
    @Immutable
    data class Items(
        val items: List<ContinueItem>,
        val read: Set<ContinueOrigin>,
        val access: Boolean = false,
    ) : ContinueState
}

// Watch Next stops taking writes in the second half of 2027, so the row reads through this seam and
// another source — Jellyfin's API, the media sessions — can stand in or join later.
fun interface ContinueWatchingSource {
    fun state(): Flow<ContinueState>
}
