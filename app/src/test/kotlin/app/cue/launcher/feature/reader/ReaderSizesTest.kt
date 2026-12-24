package app.cue.launcher.feature.reader

import androidx.compose.ui.unit.dp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ReaderSizesTest {

    @Test
    fun `a phone's big card is as wide as the phone upright, less the list's sides`() {
        val sizes = ReaderSizes.of(density = 2.625f, smallestScreenWidth = 411.dp)

        assertEquals(1016, sizes.imageSlots.bigPx)
        assertEquals(231, sizes.imageSlots.thumbnailPx)
    }

    @Test
    fun `a tablet's big card is the content's widest`() {
        assertEquals(1280, ReaderSizes.of(density = 2f, smallestScreenWidth = 800.dp).imageSlots.bigPx)
        assertEquals(1280, ReaderSizes.of(density = 2f, smallestScreenWidth = 664.dp).imageSlots.bigPx)
        assertEquals(1256, ReaderSizes.of(density = 2f, smallestScreenWidth = 652.dp).imageSlots.bigPx)
    }
}
