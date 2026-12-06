package app.cue.launcher.tv.continuewatching

import android.database.Cursor

// The names of TvContract.WatchNextPrograms' columns, spelled out: Kotlin cannot reach the constants
// the class inherits from its column interfaces, and the names are the provider's public contract.
internal object WatchNextColumns {
    const val ID = "_id"
    const val PACKAGE_NAME = "package_name"
    const val INTERNAL_PROVIDER_ID = "internal_provider_id"
    const val TITLE = "title"
    const val EPISODE_TITLE = "episode_title"
    const val SEASON_DISPLAY_NUMBER = "season_display_number"
    const val EPISODE_DISPLAY_NUMBER = "episode_display_number"
    const val TYPE = "type"
    const val WATCH_NEXT_TYPE = "watch_next_type"
    const val POSTER_ART_URI = "poster_art_uri"
    const val POSTER_ART_ASPECT_RATIO = "poster_art_aspect_ratio"
    const val THUMBNAIL_URI = "thumbnail_uri"
    const val INTENT_URI = "intent_uri"
    const val LAST_PLAYBACK_POSITION_MILLIS = "last_playback_position_millis"
    const val DURATION_MILLIS = "duration_millis"
    const val LAST_ENGAGEMENT_TIME_UTC_MILLIS = "last_engagement_time_utc_millis"
    const val BROWSABLE = "browsable"

    // Never a null projection: some TVs fail a query on a column they lack (03-IMPLEMENTACE.md §3.1).
    val PROJECTION = arrayOf(
        ID, PACKAGE_NAME, INTERNAL_PROVIDER_ID, TITLE, EPISODE_TITLE, SEASON_DISPLAY_NUMBER,
        EPISODE_DISPLAY_NUMBER, TYPE, WATCH_NEXT_TYPE, POSTER_ART_URI, POSTER_ART_ASPECT_RATIO,
        THUMBNAIL_URI, INTENT_URI, LAST_PLAYBACK_POSITION_MILLIS, DURATION_MILLIS,
        LAST_ENGAGEMENT_TIME_UTC_MILLIS, BROWSABLE,
    )

    // Without these a row has no key, so a provider lacking either yields no row at all.
    val REQUIRED = setOf(ID, PACKAGE_NAME)
}

internal data class WatchNextRow(
    val id: Long,
    val packageName: String,
    val internalProviderId: String?,
    val title: String?,
    val episodeTitle: String?,
    val seasonNumber: String?,
    val episodeNumber: String?,
    val posterArtUri: String?,
    val thumbnailUri: String?,
    val intentUri: String?,
    val positionMillis: Long?,
    val durationMillis: Long?,
    val lastEngagementMillis: Long?,
    val browsable: Boolean,
    val type: Int? = null,
)

internal fun continueItemsOf(rows: List<WatchNextRow>, labelOf: (String) -> String?): List<ContinueItem> {
    val labels = HashMap<String, String?>()
    return rows
        .filter { it.browsable }
        .mapNotNull { row -> displayTitleOf(row)?.let { row to it } }
        .sortedByDescending { (row, _) -> row.lastEngagementMillis ?: Long.MIN_VALUE }
        // The lazy row crashes on a repeated key and any app can write rows, so the key dedupes.
        .distinctBy { (row, _) -> keyOf(row) }
        .map { (row, title) ->
            ContinueItem(
                key = keyOf(row),
                packageName = row.packageName,
                serviceLabel = labels.getOrPut(row.packageName) { labelOf(row.packageName) },
                title = title,
                seasonNumber = row.seasonNumber,
                episodeNumber = row.episodeNumber,
                imageUri = artworkOf(row.thumbnailUri) ?: artworkOf(row.posterArtUri),
                intentUri = row.intentUri,
                positionMillis = row.positionMillis,
                durationMillis = row.durationMillis,
                lastEngagementMillis = row.lastEngagementMillis ?: 0L,
                kind = kindOf(row),
            )
        }
}

// Another app wrote the address, and the image loader would follow any scheme it knows: a file://
// path would have the launcher open its own files. Only a server or a content provider is taken.
internal fun artworkOf(uri: String?): String? =
    uri?.takeIf { address -> ARTWORK_SCHEMES.any { address.startsWith(it, ignoreCase = true) } }

private val ARTWORK_SCHEMES = listOf("https://", "http://", "content://", "android.resource://")

private fun displayTitleOf(row: WatchNextRow): String? =
    row.title?.takeIf { it.isNotBlank() } ?: row.episodeTitle?.takeIf { it.isNotBlank() }

// TvContract.WatchNextPrograms' TYPE_MOVIE, and TYPE_TV_SERIES to TYPE_TV_EPISODE; a provider that
// leaves the type out still marks an episode by its numbers.
internal fun kindOf(row: WatchNextRow): ContinueKind = when (row.type) {
    TYPE_MOVIE -> ContinueKind.Movie
    in TYPE_TV_SERIES..TYPE_TV_EPISODE -> ContinueKind.Series
    null -> if (row.seasonNumber != null || row.episodeNumber != null) ContinueKind.Series else ContinueKind.Other
    else -> ContinueKind.Other
}

private const val TYPE_MOVIE = 0
private const val TYPE_TV_SERIES = 1
private const val TYPE_TV_EPISODE = 3

// Provider ids and row ids get separate namespaces: an app's provider id "42" is not its row 42.
internal fun keyOf(row: WatchNextRow): String =
    row.internalProviderId?.let { "${row.packageName}/p:$it" } ?: "${row.packageName}/#${row.id}"

// A column the provider did not return reads as absent rather than failing the row.
internal fun Cursor.readWatchNextRows(): List<WatchNextRow> {
    val columns = WatchNextColumns.PROJECTION.associateWith { getColumnIndex(it) }
    fun string(name: String): String? = columns.getValue(name).takeIf { it >= 0 && !isNull(it) }
        ?.let { getString(it) }?.takeIf { it.isNotBlank() }
    fun long(name: String): Long? = columns.getValue(name).takeIf { it >= 0 && !isNull(it) }?.let { getLong(it) }

    val rows = ArrayList<WatchNextRow>(count.coerceAtLeast(0))
    while (moveToNext()) {
        val id = long(WatchNextColumns.ID)
        val packageName = string(WatchNextColumns.PACKAGE_NAME)
        if (id == null || packageName == null) continue
        rows += WatchNextRow(
            id = id,
            packageName = packageName,
            internalProviderId = string(WatchNextColumns.INTERNAL_PROVIDER_ID),
            title = string(WatchNextColumns.TITLE),
            episodeTitle = string(WatchNextColumns.EPISODE_TITLE),
            seasonNumber = string(WatchNextColumns.SEASON_DISPLAY_NUMBER),
            episodeNumber = string(WatchNextColumns.EPISODE_DISPLAY_NUMBER),
            posterArtUri = string(WatchNextColumns.POSTER_ART_URI),
            thumbnailUri = string(WatchNextColumns.THUMBNAIL_URI),
            intentUri = string(WatchNextColumns.INTENT_URI),
            positionMillis = long(WatchNextColumns.LAST_PLAYBACK_POSITION_MILLIS),
            durationMillis = long(WatchNextColumns.DURATION_MILLIS),
            lastEngagementMillis = long(WatchNextColumns.LAST_ENGAGEMENT_TIME_UTC_MILLIS),
            browsable = long(WatchNextColumns.BROWSABLE) != 0L,
            type = long(WatchNextColumns.TYPE)?.toInt(),
        )
    }
    return rows
}
