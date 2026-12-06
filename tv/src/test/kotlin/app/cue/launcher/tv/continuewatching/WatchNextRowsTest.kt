package app.cue.launcher.tv.continuewatching

import app.cue.launcher.tv.continuewatching.WatchNextColumns as C
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class WatchNextRowsTest {

    @Test
    fun `rows that are not browsable are left out`() {
        val items = continueItemsOf(listOf(row(1, browsable = false), row(2)), noLabels)

        assertEquals(listOf("com.netflix.ninja/#2"), items.map { it.key })
    }

    @Test
    fun `rows are sorted by their last engagement, newest first`() {
        val items = continueItemsOf(
            listOf(row(1, engaged = 100), row(2, engaged = 300), row(3, engaged = 200), row(4, engaged = null)),
            noLabels,
        )

        assertEquals(listOf(2L, 3L, 1L, 4L), items.map { it.key.substringAfter('#').toLong() })
    }

    @Test
    fun `duplicates of one package and provider id collapse into the most recent`() {
        val items = continueItemsOf(
            listOf(
                row(1, providerId = "ep-5", engaged = 100, title = "Older"),
                row(2, providerId = "ep-5", engaged = 200, title = "Newer"),
                row(3, providerId = "ep-5", engaged = 150, packageName = "com.disney.disneyplus"),
            ),
            noLabels,
        )

        assertEquals(listOf("com.netflix.ninja/p:ep-5", "com.disney.disneyplus/p:ep-5"), items.map { it.key })
        assertEquals("Newer", items.first().title)
    }

    @Test
    fun `the key is the package and the provider id, or the row id without one`() {
        assertEquals("com.netflix.ninja/p:abc", keyOf(row(7, providerId = "abc")))
        assertEquals("com.netflix.ninja/#7", keyOf(row(7, providerId = null)))
    }

    @Test
    fun `a provider id that spells another row's id keeps its own key`() {
        val items = continueItemsOf(
            listOf(row(42, providerId = null, engaged = 2), row(7, providerId = "42", engaged = 1)),
            noLabels,
        )

        assertEquals(listOf("com.netflix.ninja/#42", "com.netflix.ninja/p:42"), items.map { it.key })
        assertEquals(items.size, items.map { it.key }.toSet().size)
    }

    @Test
    fun `an untitled newer duplicate does not push out the titled older row`() {
        val items = continueItemsOf(
            listOf(
                row(1, providerId = "ep-5", engaged = 100, title = "Titled"),
                row(2, providerId = "ep-5", engaged = 200, title = null),
            ),
            noLabels,
        )

        assertEquals(listOf("Titled"), items.map { it.title })
    }

    @Test
    fun `a row without a title falls back to its episode title and is dropped without either`() {
        val items = continueItemsOf(
            listOf(row(1, title = null, episodeTitle = "Pilot"), row(2, title = null, episodeTitle = null)),
            noLabels,
        )

        assertEquals(listOf("Pilot"), items.map { it.title })
    }

    @Test
    fun `the thumbnail wins over the poster and labels are looked up once per package`() {
        val asked = mutableListOf<String>()
        val items = continueItemsOf(
            listOf(
                row(1, thumbnail = "https://img/t", poster = "https://img/p", engaged = 2),
                row(2, thumbnail = null, poster = "content://art/p", engaged = 1),
            ),
        ) { asked += it; "Netflix" }

        assertEquals(listOf("https://img/t", "content://art/p"), items.map { it.imageUri })
        assertEquals(listOf("Netflix", "Netflix"), items.map { it.serviceLabel })
        assertEquals(listOf("com.netflix.ninja"), asked)
    }

    @Test
    fun `artwork that is no server or provider address is left out`() {
        val items = continueItemsOf(
            listOf(
                row(1, thumbnail = "file:///data/data/app.cue.launcher/x.png", poster = "https://img/p", engaged = 3),
                row(2, thumbnail = "FILE:///sdcard/x.png", poster = "javascript:x", engaged = 2),
                row(3, thumbnail = "android.resource://com.netflix.ninja/1", engaged = 1),
            ),
        ) { null }

        assertEquals(listOf("https://img/p", null, "android.resource://com.netflix.ninja/1"), items.map { it.imageUri })
    }

    @Test
    fun `progress and remaining time need both a duration and a position`() {
        val item = continueItemsOf(listOf(row(1, position = 30 * MINUTE, duration = 120 * MINUTE)), noLabels).single()
        val noDuration = continueItemsOf(listOf(row(1, position = 30 * MINUTE, duration = null)), noLabels).single()
        val noPosition = continueItemsOf(listOf(row(1, position = null, duration = 120 * MINUTE)), noLabels).single()

        assertEquals(0.25f, item.progress)
        assertEquals(90 * MINUTE, item.remainingMillis)
        assertNull(noDuration.progress)
        assertNull(noDuration.remainingMillis)
        assertNull(noPosition.progress)
        assertNull(noPosition.remainingMillis)
    }

    @Test
    fun `a position outside the duration is clamped to it`() {
        val negative = continueItemsOf(listOf(row(1, position = -5 * MINUTE, duration = 120 * MINUTE)), noLabels)
        val overshooting = continueItemsOf(listOf(row(1, position = 200 * MINUTE, duration = 120 * MINUTE)), noLabels)

        assertEquals(0f, negative.single().progress)
        assertEquals(120 * MINUTE, negative.single().remainingMillis)
        assertEquals(1f, overshooting.single().progress)
        assertEquals(0L, overshooting.single().remainingMillis)
    }

    @Test
    fun `the cursor is read by column name and a missing column reads as absent`() {
        val columns = listOf(C.ID, C.PACKAGE_NAME, C.TITLE, C.LAST_ENGAGEMENT_TIME_UTC_MILLIS)
        val cursor = watchNextCursor(
            mapOf(
                C.ID to 5L,
                C.PACKAGE_NAME to "org.jellyfin.androidtv",
                C.TITLE to "Film",
                C.LAST_ENGAGEMENT_TIME_UTC_MILLIS to 9L,
            ),
            columns = columns,
        )

        val row = cursor.readWatchNextRows().single()

        assertEquals(row(5, packageName = "org.jellyfin.androidtv", title = "Film", engaged = 9), row)
    }

    @Test
    fun `rows without an id or a package are skipped and browsable 0 is read as hidden`() {
        val cursor = watchNextCursor(
            mapOf(C.ID to null, C.PACKAGE_NAME to "a", C.TITLE to "x"),
            mapOf(C.ID to 2L, C.PACKAGE_NAME to null, C.TITLE to "x"),
            mapOf(C.ID to 3L, C.PACKAGE_NAME to "a", C.TITLE to "x", C.BROWSABLE to 0),
        )

        val rows = cursor.readWatchNextRows()

        assertEquals(listOf(3L), rows.map { it.id })
        assertEquals(false, rows.single().browsable)
    }

    @Test
    fun `the type sorts a title into movies, series or neither, and an untyped episode still counts as one`() {
        val kinds = listOf(0, 1, 2, 3, 4, null).map { type -> kindOf(row(1).copy(type = type)) }
        val untypedEpisode = kindOf(row(1).copy(episodeNumber = "5"))

        assertEquals(
            listOf(
                ContinueKind.Movie,
                ContinueKind.Series,
                ContinueKind.Series,
                ContinueKind.Series,
                ContinueKind.Other,
                ContinueKind.Other,
            ),
            kinds,
        )
        assertEquals(ContinueKind.Series, untypedEpisode)
    }

    @Test
    fun `the type column is read and reaches the item`() {
        val cursor = watchNextCursor(mapOf(C.ID to 1L, C.PACKAGE_NAME to "a", C.TITLE to "x", C.TYPE to 3))

        val items = continueItemsOf(cursor.readWatchNextRows(), noLabels)

        assertEquals(ContinueKind.Series, items.single().kind)
    }

    private val noLabels: (String) -> String? = { null }

    @Suppress("LongParameterList")
    private fun row(
        id: Long,
        packageName: String = "com.netflix.ninja",
        providerId: String? = null,
        title: String? = "Title $id",
        episodeTitle: String? = null,
        thumbnail: String? = null,
        poster: String? = null,
        position: Long? = null,
        duration: Long? = null,
        engaged: Long? = id,
        browsable: Boolean = true,
    ) = WatchNextRow(
        id = id,
        packageName = packageName,
        internalProviderId = providerId,
        title = title,
        episodeTitle = episodeTitle,
        seasonNumber = null,
        episodeNumber = null,
        posterArtUri = poster,
        thumbnailUri = thumbnail,
        intentUri = null,
        positionMillis = position,
        durationMillis = duration,
        lastEngagementMillis = engaged,
        browsable = browsable,
    )

    private companion object {
        const val MINUTE = 60_000L
    }
}
