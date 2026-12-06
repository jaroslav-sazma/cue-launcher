package app.cue.launcher.tv.apps

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

// Thirteen apps in six columns: rows 0–5, 6–11 and a last row holding 12 alone.
class GridNavigationTest {

    @ParameterizedTest
    @CsvSource("0, 6", "3, 9", "5, 11", "6, 12")
    fun `down holds the column`(from: Int, to: Int) {
        assertEquals(GridTarget.Item(to), gridTarget(from, COUNT, COLUMNS, GridStep.Down))
    }

    @ParameterizedTest
    @CsvSource("7", "9", "11")
    fun `down into a shorter last row takes its nearest app`(from: Int) {
        assertEquals(GridTarget.Item(12), gridTarget(from, COUNT, COLUMNS, GridStep.Down))
    }

    @ParameterizedTest
    @CsvSource("6, 0", "11, 5", "12, 6")
    fun `up holds the column`(from: Int, to: Int) {
        assertEquals(GridTarget.Item(to), gridTarget(from, COUNT, COLUMNS, GridStep.Up))
    }

    @ParameterizedTest
    @CsvSource("0", "2", "5")
    fun `up from the first row goes to the header`(from: Int) {
        assertEquals(GridTarget.Header, gridTarget(from, COUNT, COLUMNS, GridStep.Up))
    }

    @Test
    fun `down from the last row goes to the search field`() {
        assertEquals(GridTarget.Search, gridTarget(12, COUNT, COLUMNS, GridStep.Down))
    }

    @Test
    fun `a full last row goes down to the search field from every column`() {
        (6..11).forEach { assertEquals(GridTarget.Search, gridTarget(it, 12, COLUMNS, GridStep.Down)) }
    }

    @Test
    fun `a single row is both the first and the last`() {
        assertEquals(GridTarget.Header, gridTarget(2, 4, COLUMNS, GridStep.Up))
        assertEquals(GridTarget.Search, gridTarget(2, 4, COLUMNS, GridStep.Down))
    }

    @Test
    fun `up from the search field returns to the app it came from`() {
        assertEquals(12, gridReturnFromSearch(12, COUNT, COLUMNS))
        assertEquals(9, gridReturnFromSearch(9, 12, COLUMNS))
    }

    @Test
    fun `up from the search field holds the remembered column in the last row`() {
        assertEquals(9, gridReturnFromSearch(3, 12, COLUMNS))
        assertEquals(12, gridReturnFromSearch(4, COUNT, COLUMNS))
    }

    @Test
    fun `up from the search field without a remembered app goes to the last row's start`() {
        assertEquals(12, gridReturnFromSearch(null, COUNT, COLUMNS))
    }

    @Test
    fun `an empty grid has nothing to return to`() {
        assertNull(gridReturnFromSearch(null, 0, COLUMNS))
    }

    private companion object {
        const val COLUMNS = 6
        const val COUNT = 13
    }
}
