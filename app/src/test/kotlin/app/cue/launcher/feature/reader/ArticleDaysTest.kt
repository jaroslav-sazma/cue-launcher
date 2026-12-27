package app.cue.launcher.feature.reader

import app.cue.launcher.data.reader.db.ArticleKey
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class ArticleDaysTest {

    private val prague = ZoneId.of("Europe/Prague")

    private val now = at(2026, 12, 24, 10, 0)

    @Test
    fun `articles fall into the local day they were published, today and yesterday by name`() {
        val keys = listOf(
            key(1, at(2026, 12, 21, 8, 0)),
            key(2, at(2026, 12, 23, 9, 0)),
            key(3, at(2026, 12, 23, 22, 0)),
            key(4, at(2026, 12, 24, 0, 5)),
            key(5, at(2026, 12, 24, 9, 45)),
        )

        val layout = ArticleLayout.of(keys, now, prague, archive = false)

        assertEquals(
            listOf(LocalDate.of(2026, 12, 21), LocalDate.of(2026, 12, 23), LocalDate.of(2026, 12, 24)),
            layout.days.map { it.date },
        )
        assertEquals(listOf(DayName.OTHER, DayName.YESTERDAY, DayName.TODAY), layout.days.map { it.name })
        assertEquals(listOf(0, 1, 3), layout.days.indices.map(layout::dayStart))
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), layout.ids.toList())
        assertEquals(2, layout.indexOf(3L))
        assertEquals(-1, layout.indexOf(9L))
        assertTrue(5L in layout)
        assertEquals(5L, layout.newestId)
        assertNull(ArticleLayout.EMPTY.newestId)
    }

    @Test
    fun `midnight is the phone's own, so the same two instants are two days in one zone and one in another`() {
        // 23:30 in Prague on the 23rd is 22:30 UTC, still the 23rd; in Tokyo it is the 24th.
        val late = at(2026, 12, 23, 23, 30)
        val early = at(2026, 12, 24, 0, 30)
        val keys = listOf(key(1, late), key(2, early))

        val inPrague = ArticleLayout.of(keys, now, prague, archive = false)
        val inTokyo = ArticleLayout.of(keys, now, ZoneId.of("Asia/Tokyo"), archive = false)

        assertEquals(listOf(DayName.YESTERDAY, DayName.TODAY), inPrague.days.map { it.name })
        assertEquals(1, inTokyo.days.size)
        assertEquals(LocalDate.of(2026, 12, 24), inTokyo.days.single().date)
    }

    @Test
    fun `past midnight the same keys rename their days at the next build`() {
        val keys = listOf(key(1, at(2026, 12, 23, 9, 0)), key(2, at(2026, 12, 24, 9, 0)))

        val evening = ArticleLayout.of(keys, at(2026, 12, 24, 23, 59), prague, archive = false)
        val morning = ArticleLayout.of(keys, at(2026, 12, 25, 0, 1), prague, archive = false)

        assertEquals(listOf(DayName.YESTERDAY, DayName.TODAY), evening.days.map { it.name })
        assertEquals(listOf(DayName.OTHER, DayName.YESTERDAY), morning.days.map { it.name })
    }

    @Test
    fun `newest first gives the days in the list's order, today first`() {
        val keys = listOf(key(2, at(2026, 12, 24, 9, 0)), key(1, at(2026, 12, 22, 9, 0)))

        val layout = ArticleLayout.of(keys, now, prague, archive = false)

        assertEquals(listOf(DayName.TODAY, DayName.OTHER), layout.days.map { it.name })
    }

    @Test
    fun `a day of another year says so, this year's does not`() {
        val keys = listOf(key(1, at(2025, 12, 30, 9, 0)), key(2, at(2026, 1, 2, 9, 0)))

        val layout = ArticleLayout.of(keys, at(2026, 1, 3, 9, 0), prague, archive = false)

        assertEquals(listOf(false, true), layout.days.map { it.thisYear })
    }

    @Test
    fun `mark day is offered while the day has something unread, never in the read view`() {
        val keys = listOf(
            key(1, at(2026, 12, 23, 9, 0), read = true),
            key(2, at(2026, 12, 23, 10, 0), read = true),
            key(3, at(2026, 12, 24, 9, 0), read = true),
            key(4, at(2026, 12, 24, 9, 30)),
        )

        val unread = ArticleLayout.of(keys, now, prague, archive = false)
        val archive = ArticleLayout.of(keys, now, prague, archive = true)

        assertEquals(listOf(false, true), unread.days.map { it.hasUnread })
        assertEquals(listOf(false, false), archive.days.map { it.hasUnread })
    }

    @Test
    fun `segments are first, middle and last within a day, and a day of one is single`() {
        val keys = listOf(
            key(1, at(2026, 12, 22, 9, 0)),
            key(2, at(2026, 12, 23, 9, 0)),
            key(3, at(2026, 12, 23, 10, 0)),
            key(4, at(2026, 12, 23, 11, 0)),
        )

        val layout = ArticleLayout.of(keys, now, prague, archive = false)

        assertEquals(Segment(0, 1), layout.segmentOf(0))
        assertEquals(Segment(0, 3), layout.segmentOf(1))
        assertEquals(Segment(1, 3), layout.segmentOf(2))
        assertEquals(Segment(2, 3), layout.segmentOf(3))
    }

    @Test
    fun `items map to articles and back around the headers`() {
        val keys = listOf(
            key(1, at(2026, 12, 22, 9, 0)),
            key(2, at(2026, 12, 23, 9, 0)),
            key(3, at(2026, 12, 23, 10, 0)),
        )
        val layout = ArticleLayout.of(keys, now, prague, archive = false)
        // [header 22nd, 1, header 23rd, 2, 3]

        assertEquals(listOf(0, 2), layout.days.indices.map(layout::headerItem))
        assertEquals(listOf(1, 3, 4), layout.ids.indices.map(layout::itemOf))
        assertEquals(listOf(0, 0, 1, 1, 2), (0..4).map(layout::articleFrom))
        assertEquals(listOf(0, 1, 1), layout.ids.indices.map(layout::dayOf))
    }

    @Test
    fun `the big card is the first article of a day with a big picture, in list order, never in the read view`() {
        val keys = listOf(
            key(1, at(2026, 12, 23, 9, 0)),
            key(2, at(2026, 12, 23, 10, 0), big = true),
            key(3, at(2026, 12, 23, 11, 0), big = true),
            key(4, at(2026, 12, 24, 9, 0), big = true),
        )

        val unread = ArticleLayout.of(keys, now, prague, archive = false)
        val archive = ArticleLayout.of(keys, now, prague, archive = true)

        assertEquals(listOf(false, true, false, true), keys.indices.map { unread.kindOf(it) == CardKind.BIG })
        assertTrue(keys.indices.none { archive.kindOf(it) == CardKind.BIG })
    }

    @Test
    fun `a read big card stays big, a source's list picks its own, and an earlier arrival takes the big card`() {
        val keys = listOf(
            key(1, at(2026, 12, 24, 8, 0), read = true, image = true, big = true),
            key(2, at(2026, 12, 24, 9, 0), image = true, big = true),
            key(3, at(2026, 12, 24, 10, 0), image = true, big = true),
        )
        fun big(of: List<ArticleKey>, newest: Boolean = false): List<Long> {
            val ordered = if (newest) of.reversed() else of
            val layout = ArticleLayout.of(ordered, now, prague, archive = false)
            return ordered.indices.filter { layout.kindOf(it) == CardKind.BIG }.map { ordered[it].id }
        }

        assertEquals(listOf(1L), big(keys))
        // The source of the last two only: its list begins at the second.
        assertEquals(listOf(2L), big(keys.drop(1)))
        // Newest first, the first in the list's order is the newest.
        assertEquals(listOf(3L), big(keys, newest = true))
        // A load brings an article from earlier that day: the big card moves to it.
        assertEquals(listOf(0L), big(listOf(key(0, at(2026, 12, 24, 7, 0), image = true, big = true)) + keys))
    }

    @Test
    fun `an empty list has no days and no articles`() {
        val layout = ArticleLayout.of(emptyList(), now, prague, archive = false)

        assertEquals(0, layout.ids.size)
        assertEquals(0, layout.articleFrom(0))
        assertTrue(layout.days.isEmpty())
    }

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(prague).toInstant().toEpochMilli()

    @Test
    fun `a day's bounds are its own midnights, twenty-three hours in spring and twenty-five in autumn`() {
        // Prague moves to summer time at 2:00 on 29 March 2026 and back at 3:00 on 25 October.
        val keys = listOf(
            key(1, at(2026, 3, 28, 23, 30)),
            key(2, at(2026, 3, 29, 1, 30)),
            key(3, at(2026, 3, 29, 23, 30)),
            key(4, at(2026, 10, 25, 0, 30)),
            key(5, at(2026, 10, 25, 23, 30)),
        )

        val days = ArticleLayout.of(keys, now, prague, archive = false).days

        assertEquals(
            listOf(LocalDate.of(2026, 3, 28), LocalDate.of(2026, 3, 29), LocalDate.of(2026, 10, 25)),
            days.map { it.date },
        )
        assertEquals(listOf(24L, 23L, 25L), days.map { (it.to - it.from) / HOUR })
        assertEquals(at(2026, 3, 29, 0, 0), days[1].from)
        assertEquals(at(2026, 3, 30, 0, 0), days[1].to)
        assertEquals(days[0].to, days[1].from)
        keys.forEach { key ->
            assertEquals(1, days.count { key.time >= it.from && key.time < it.to }) { "$key" }
        }
    }

    @Test
    fun `every article lands in its own local day across a change of the clocks, in either order`() {
        // Every 20 minutes for 72 hours, through the missing hour of 29 March and the repeated one of
        // 25 October.
        val autumn = (0 until 3 * 72).map { at(2026, 10, 24, 0, 0) + it * 20 * MINUTE }
        val spring = (0 until 3 * 72).map { at(2026, 3, 28, 0, 0) + it * 20 * MINUTE }
        val times = spring + autumn
        val oldest = times.mapIndexed { index, time -> key(index + 1L, time) }

        listOf(oldest, oldest.reversed()).forEach { keys ->
            val layout = ArticleLayout.of(keys, now, prague, archive = false)

            val expected = keys.map { Instant.ofEpochMilli(it.time).atZone(prague).toLocalDate() }
            assertEquals(expected.distinct(), layout.days.map { it.date })
            keys.indices.forEach { article ->
                val day = layout.days[layout.dayOf(article)]
                assertEquals(expected[article], day.date) { "${keys[article]}" }
                assertTrue(keys[article].time >= day.from && keys[article].time < day.to)
            }
        }
        val days = ArticleLayout.of(oldest, now, prague, archive = false).days
        assertEquals(listOf(24L, 23L, 24L, 24L, 24L, 25L, 24L), days.map { (it.to - it.from) / HOUR })
    }

    @Test
    fun `the bounds are of the zone the list was grouped in`() {
        val keys = listOf(key(1, at(2026, 12, 23, 23, 30)))

        val zone = ZoneId.of("Asia/Tokyo")
        val tokyo = ArticleLayout.of(keys, now, zone, archive = false).days.single()

        assertEquals(LocalDate.of(2026, 12, 24), tokyo.date)
        assertEquals(LocalDateTime.of(2026, 12, 24, 0, 0).atZone(zone).toInstant().toEpochMilli(), tokyo.from)
    }

    @Test
    fun `a placeholder knows whether its row has a picture, and the big card wins over it`() {
        val keys = listOf(
            key(1, at(2026, 12, 23, 9, 0)),
            key(2, at(2026, 12, 23, 10, 0), image = true),
            key(3, at(2026, 12, 24, 9, 0), image = true, big = true),
        )

        val layout = ArticleLayout.of(keys, now, prague, archive = false)

        assertEquals(listOf(CardKind.TEXT, CardKind.IMAGE, CardKind.BIG), keys.indices.map(layout::kindOf))
        assertEquals(keys.map { it.time }, keys.indices.map(layout::timeOf))
    }

    @Test
    fun `a time in the minute of midnight, the phone's or UTC, is a date without a time`() {
        assertNull(publishedTime(at(2026, 12, 24, 0, 0), prague))
        assertNull(publishedTime(at(2026, 12, 24, 0, 0) + 15_000, prague))
        assertNull(publishedTime(Instant.parse("2026-12-24T00:00:00Z").toEpochMilli(), prague))
        assertEquals(LocalTime.of(0, 5), publishedTime(at(2026, 12, 24, 0, 5), prague))
        assertEquals(LocalTime.of(9, 45), publishedTime(at(2026, 12, 24, 9, 45), prague))
    }

    private fun key(id: Long, time: Long, read: Boolean = false, image: Boolean = false, big: Boolean = false) =
        ArticleKey(id, time, read = read, hasImage = image, bigImage = big)

    private companion object {
        const val HOUR = 3_600_000L

        const val MINUTE = 60_000L
    }
}
