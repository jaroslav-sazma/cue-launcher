package app.cue.launcher.feature.reader

import androidx.compose.foundation.lazy.LazyListItemInfo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SourceReorderTest {

    @Test
    fun `the rows take the moved order, and a source added since stays last`() {
        val rows = listOf(1L, 2L, 3L, 4L).map(::row)

        assertEquals(listOf(3L, 1L, 2L, 4L), inOrder(rows, listOf(3, 1, 2)).map { it.feedId })
        // A source removed meanwhile leaves no gap.
        assertEquals(listOf(4L, 1L), inOrder(listOf(row(1), row(4)), listOf(4, 3, 1)).map { it.feedId })
    }

    @Test
    fun `a held row takes a neighbour's place once its middle is past the neighbour's`() {
        val rows = slots(100, 100, 100, 100)

        assertEquals(1, reorderTarget(rows, rows[1], top = 100f))
        assertEquals(1, reorderTarget(rows, rows[1], top = 200f))
        assertEquals(2, reorderTarget(rows, rows[1], top = 201f))
        assertEquals(3, reorderTarget(rows, rows[1], top = 320f))
        assertEquals(1, reorderTarget(rows, rows[1], top = 0f))
        assertEquals(0, reorderTarget(rows, rows[1], top = -1f))
        assertEquals(0, reorderTarget(rows, rows[3], top = -500f))
    }

    @Test
    fun `rows of different heights do not change places back and forth`() {
        for ((first, second) in listOf(100 to 300, 300 to 100)) {
            val before = slots(first, second)
            val top = (0..first + second).first { reorderTarget(before, before[0], it.toFloat()) == 1 }.toFloat()

            val after = slots(second, first)
            assertEquals(1, reorderTarget(after, after[1], top))
        }
    }

    private fun row(id: Long) =
        SourceRowUi(id, SourceLabel("Source $id", "source$id.example"), "https://source$id.example/", SourceStatus.New)

    private fun slots(vararg sizes: Int): List<LazyListItemInfo> =
        sizes.mapIndexed { index, size -> Slot(index, offset = sizes.take(index).sum(), size = size) }

    private class Slot(override val index: Int, override val offset: Int, override val size: Int) : LazyListItemInfo {
        override val key: Any = index
    }
}
