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

sealed interface ContinueState {
    data object Loading : ContinueState

    data object NeedsPermission : ContinueState

    @Immutable
    data class Items(val items: List<ContinueItem>) : ContinueState
}

// Watch Next stops taking writes in the second half of 2027, so the row reads through this seam and
// another source — Jellyfin's API, the media sessions — can stand in or join later.
fun interface ContinueWatchingSource {
    fun state(): Flow<ContinueState>
}
