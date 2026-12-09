package app.cue.launcher.tv.continuewatching

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import app.cue.launcher.tv.helper.HelperProtocol
import app.cue.launcher.tv.helper.isVideoId
import kotlinx.coroutines.flow.Flow

// What the helper told of a YouTube video, one row per video (design §5.3). Nothing of it leaves the
// TV, and switching YouTube off deletes it all.
@Entity(tableName = "youtube_progress")
data class YoutubeProgressEntity(
    @PrimaryKey val videoId: String,
    val title: String,
    val channel: String?,
    val positionMs: Long,
    val durationMs: Long,
    val lastWatchedMillis: Long,
)

// The retention runs inside each write and at the screen's start; nothing is scheduled.
@Dao
abstract class YoutubeProgressDao {
    @Query("SELECT * FROM youtube_progress ORDER BY lastWatchedMillis DESC")
    abstract fun observe(): Flow<List<YoutubeProgressEntity>>

    @Query("SELECT * FROM youtube_progress")
    protected abstract suspend fun all(): List<YoutubeProgressEntity>

    @Upsert
    protected abstract suspend fun upsert(row: YoutubeProgressEntity)

    @Query("DELETE FROM youtube_progress WHERE videoId IN (:ids)")
    protected abstract suspend fun delete(ids: List<String>)

    @Query("DELETE FROM youtube_progress")
    protected abstract suspend fun deleteAll()

    @Query("DELETE FROM hidden_continue WHERE itemKey LIKE 'yt/%'")
    protected abstract suspend fun deleteHidden()

    @Query(
        "SELECT EXISTS(SELECT 1 FROM youtube_progress) OR " +
            "EXISTS(SELECT 1 FROM hidden_continue WHERE itemKey LIKE 'yt/%')",
    )
    abstract suspend fun anyLeft(): Boolean

    @Transaction
    open suspend fun record(row: YoutubeProgressEntity, nowMillis: Long) {
        when (youtubeVerdictOf(row.positionMs, row.durationMs)) {
            YoutubeVerdict.Keep -> upsert(row)
            YoutubeVerdict.Finished -> delete(listOf(row.videoId))
            YoutubeVerdict.Ignore -> Unit
        }
        prune(nowMillis)
    }

    @Transaction
    open suspend fun prune(nowMillis: Long) {
        val stale = staleProgressOf(all(), nowMillis)
        if (stale.isNotEmpty()) delete(stale)
    }

    @Transaction
    open suspend fun clear() {
        deleteAll()
        deleteHidden()
    }
}

internal enum class YoutubeVerdict { Keep, Finished, Ignore }

// Only what was started and not finished is kept: no live stream (no length), nothing under two
// minutes or watched for less than half a minute; a video watched to 95 %, or to its last minute,
// is done and goes at once. A short watch leaves an earlier row as it was.
internal fun youtubeVerdictOf(positionMs: Long, durationMs: Long): YoutubeVerdict = when {
    durationMs < YOUTUBE_MIN_DURATION_MS -> YoutubeVerdict.Ignore
    positionMs * PERCENT >= durationMs * FINISHED_PERCENT || durationMs - positionMs < LAST_MINUTE_MS ->
        YoutubeVerdict.Finished
    positionMs < MIN_POSITION_MS -> YoutubeVerdict.Ignore
    else -> YoutubeVerdict.Keep
}

// The rows past the 30 watched last, and any not watched for 30 days.
internal fun staleProgressOf(rows: List<YoutubeProgressEntity>, nowMillis: Long): List<String> =
    rows.sortedByDescending { it.lastWatchedMillis }
        .filterIndexed { index, row -> index >= MAX_ROWS || nowMillis - row.lastWatchedMillis > MAX_AGE_MS }
        .map { it.videoId }

// The helper's record as the provider takes it, or null for anything out of shape: it comes from
// another process, and only what fits is stored. A title or channel too long is cut, not refused.
@Suppress("LongParameterList", "ReturnCount") // the record's fields; a return per part it refuses
internal fun youtubeRecordOf(
    id: String?,
    title: String?,
    channel: String?,
    positionMs: Long?,
    durationMs: Long?,
    atMillis: Long?,
    nowMillis: Long,
): YoutubeProgressEntity? {
    val videoId = id?.takeIf(::isVideoId) ?: return null
    val name = textOf(title) ?: return null
    if (positionMs == null || durationMs == null || atMillis == null) return null
    if (!timesFit(positionMs, durationMs, atMillis, nowMillis)) return null
    return YoutubeProgressEntity(videoId, name, textOf(channel), positionMs, durationMs, lastWatchedMillis = atMillis)
}

private fun textOf(text: String?): String? = text?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_TEXT)

// A live stream has no length, which the verdict leaves out; a position past a known length or a time
// off the clock is no record at all.
private fun timesFit(positionMs: Long, durationMs: Long, atMillis: Long, nowMillis: Long): Boolean =
    durationMs in -1..MAX_DURATION_MS &&
        positionMs in 0..MAX_DURATION_MS &&
        (durationMs <= 0 || positionMs <= durationMs) &&
        atMillis <= nowMillis + CLOCK_SLACK_MS &&
        nowMillis - atMillis <= MAX_AGE_MS

// A row as the Continue row shows it, under the app it came from; the link opens YouTube itself.
internal fun youtubeItemOf(row: YoutubeProgressEntity, packageName: String, serviceLabel: String?) = ContinueItem(
    key = YOUTUBE_KEY_PREFIX + row.videoId,
    packageName = packageName,
    serviceLabel = serviceLabel,
    title = row.title,
    seasonNumber = null,
    episodeNumber = null,
    imageUri = youtubeThumbnailOf(row.videoId),
    intentUri = youtubeIntentUriOf(row.videoId, row.positionMs),
    positionMillis = row.positionMs,
    durationMillis = row.durationMs,
    lastEngagementMillis = row.lastWatchedMillis,
    kind = ContinueKind.Other,
    subtitle = row.channel,
)

// Through the existing deep link and its fallback to the app (review N2). A few seconds back, so the
// viewer catches where they were; YouTube then starts there without asking who is watching.
internal fun youtubeIntentUriOf(videoId: String, positionMs: Long): String {
    val seconds = (positionMs / MILLIS_PER_SECOND - RESUME_BACK_SECONDS).coerceAtLeast(0)
    return "intent://www.youtube.com/watch?v=$videoId&t=${seconds}s#Intent;scheme=https;" +
        "package=${HelperProtocol.YOUTUBE_PACKAGE};end"
}

// 16:9 stills (review N1): the largest first; not every video has it, so the image loader steps down
// on an error (youtubeThumbnailFallbacksOf).
internal fun youtubeThumbnailOf(videoId: String): String = "$THUMBNAIL_BASE$videoId/$LARGEST_THUMBNAIL"

internal fun youtubeThumbnailFallbacksOf(uri: String): List<String> {
    val videoId = uri.takeIf { it.startsWith(THUMBNAIL_BASE) && it.endsWith("/$LARGEST_THUMBNAIL") }
        ?.removePrefix(THUMBNAIL_BASE)?.removeSuffix("/$LARGEST_THUMBNAIL")?.takeIf(::isVideoId)
        ?: return emptyList()
    return SMALLER_THUMBNAILS.map { "$THUMBNAIL_BASE$videoId/$it" }
}

const val YOUTUBE_KEY_PREFIX = "yt/"

// The helper tells nothing shorter either, so a pre-roll ad gives way to the video after it.
internal const val YOUTUBE_MIN_DURATION_MS = 2 * 60_000L

private const val THUMBNAIL_BASE = "https://i.ytimg.com/vi/"
private const val LARGEST_THUMBNAIL = "maxresdefault.jpg"
private val SMALLER_THUMBNAILS = listOf("hq720.jpg", "mqdefault.jpg")

private const val MILLIS_PER_SECOND = 1_000L
private const val RESUME_BACK_SECONDS = 5L
private const val MIN_POSITION_MS = 30_000L
private const val LAST_MINUTE_MS = 60_000L
private const val PERCENT = 100L
private const val FINISHED_PERCENT = 95L
private const val MAX_ROWS = 30
private const val MAX_AGE_MS = 30L * 24 * 60 * 60_000L
private const val MAX_DURATION_MS = 7L * 24 * 60 * 60_000L
private const val CLOCK_SLACK_MS = 60_000L
private const val MAX_TEXT = 300
